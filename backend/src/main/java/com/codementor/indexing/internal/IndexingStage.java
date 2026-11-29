package com.codementor.indexing.internal;

import com.codementor.jobs.JobContext;
import com.codementor.jobs.JobStage;
import com.codementor.jobs.JobType;
import com.codementor.jobs.Jobs;
import com.codementor.project.ProjectStatus;
import com.codementor.project.Projects;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/**
 * The INDEXING stage of {@code IMPORT_PIPELINE} and {@code REANALYZE} (REPOSITORY_PROCESSING.md
 * §7–8): builds chunks with their full-text vectors and commits them, so keyword search works as
 * soon as the job ends (FR-035). Embedding runs afterwards as a separate background {@code REINDEX}
 * job, so the project is usable while vectors are computed and stays usable if Ollama is down.
 */
@Component
class IndexingStage implements JobStage {

  private static final Logger log = LoggerFactory.getLogger(IndexingStage.class);
  static final String VERSION_KEY = "indexVersionId";

  private final IndexBuilder builder;
  private final IndexRepository repository;
  private final Projects projects;
  private final ObjectProvider<Jobs> jobs; // lazy: the job manager is built from the stages

  IndexingStage(
      IndexBuilder builder,
      IndexRepository repository,
      Projects projects,
      ObjectProvider<Jobs> jobs) {
    this.builder = builder;
    this.repository = repository;
    this.projects = projects;
    this.jobs = jobs;
  }

  @Override
  public JobType jobType() {
    return JobType.IMPORT_PIPELINE;
  }

  @Override
  public Set<JobType> jobTypes() {
    return Set.of(JobType.IMPORT_PIPELINE, JobType.REANALYZE);
  }

  @Override
  public String name() {
    return "INDEXING";
  }

  @Override
  public int order() {
    return 40;
  }

  @Override
  public void run(JobContext ctx) {
    projects.setStatus(ctx.projectId(), ProjectStatus.INDEXING);
    ctx.message("Building the search index…");
    UUID versionId = builder.build(ctx);
    ctx.checkpoint(Map.of(VERSION_KEY, versionId.toString()));
  }

  @Override
  public void afterAll(JobContext ctx) {
    if (ctx.type() == JobType.REANALYZE) {
      projects.setStatus(ctx.projectId(), ProjectStatus.READY);
      ctx.progress(1.0);
      ctx.message("Analysis complete");
      ctx.result("PROJECT", ctx.projectId());
    }
    Object version = ctx.resumeState().get(VERSION_KEY);
    repository
        .latest(ctx.projectId())
        .filter(v -> v.status().equals("BUILDING"))
        .ifPresent(v -> {
          try {
            jobs.getObject()
                .submit(JobType.REINDEX, ctx.projectId(), Map.of(VERSION_KEY, v.id().toString()));
          } catch (RuntimeException e) {
            // Keyword search already works; embedding can be started later ("Resume indexing").
            log.warn(
                "Could not start embedding for project {} (version {}): {}",
                ctx.projectId(),
                version,
                e.getMessage());
          }
        });
  }

  @Override
  public void aborted(JobContext ctx, Throwable cause, boolean cancelled) {
    repository
        .latest(ctx.projectId())
        .filter(v -> v.status().equals("BUILDING"))
        .ifPresent(v -> repository.fail(v.id(), cancelled ? "CANCELLED" : "INDEXING_FAILED"));
    if (!cancelled) log.error("Indexing of project {} failed", ctx.projectId(), cause);
    // Analysis results stay usable; the index can be rebuilt (RP §9).
    if (projects.exists(ctx.projectId())) {
      projects.setStatus(
          ctx.projectId(),
          ctx.type() == JobType.REANALYZE ? ProjectStatus.READY : ProjectStatus.PARTIAL);
    }
  }
}
