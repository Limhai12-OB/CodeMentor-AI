package com.codementor.ingestion.internal;

import com.codementor.ingestion.ProjectSourceReady;
import com.codementor.jobs.JobContext;
import com.codementor.jobs.JobStage;
import com.codementor.jobs.JobType;
import com.codementor.project.DiagnosticRecord;
import com.codementor.project.FileRecord;
import com.codementor.project.ProjectStatus;
import com.codementor.project.Projects;
import com.codementor.security.SecretScanner;
import com.codementor.workspace.Workspace;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

/**
 * Ingestion's stages of the {@code IMPORT_PIPELINE} job (REPOSITORY_PROCESSING.md §1, §9):
 * EXTRACTING (GitHub download, then safe extraction) and SCANNING (inventory, filters, secrets).
 * Later stages (ANALYZING, INDEXING) are contributed by their modules. A failure or cancellation in
 * these stages removes the workspace and the project rows (FR-018); the job keeps the reason.
 */
final class ImportPipeline {

  static final String UPLOAD = "upload.zip";
  private static final Logger log = LoggerFactory.getLogger(ImportPipeline.class);

  private ImportPipeline() {}

  /** FR-018: no partial files or rows remain after failure or cancellation. */
  static void cleanup(Projects projects, Workspace workspace, UUID projectId) {
    try {
      projects.delete(projectId); // workspace removed after commit (ProjectDeleted)
    } catch (RuntimeException e) {
      log.warn("Cleanup of project {} rows failed: {}", projectId, e.getMessage());
    }
    workspace.delete(projectId);
  }

  /** EXTRACTING. */
  @Component
  static class ExtractStage implements JobStage {
    private final Projects projects;
    private final Workspace workspace;
    private final IngestionProperties properties;
    private final GithubClient github;
    private final SafeZipExtractor extractor;

    ExtractStage(
        Projects projects,
        Workspace workspace,
        IngestionProperties properties,
        GithubClient github) {
      this.projects = projects;
      this.workspace = workspace;
      this.properties = properties;
      this.github = github;
      this.extractor = new SafeZipExtractor(properties.filter().archiveExtensions());
    }

    @Override
    public JobType jobType() {
      return JobType.IMPORT_PIPELINE;
    }

    @Override
    public String name() {
      return "EXTRACTING";
    }

    @Override
    public int order() {
      return 10;
    }

    @Override
    public void run(JobContext ctx) throws Exception {
      UUID projectId = ctx.projectId();
      if (!projects.exists(projectId)) {
        throw new com.codementor.jobs.JobCancelledException(); // deleted before it started
      }
      Path archive = workspace.tmpDir(projectId).resolve(UPLOAD);
      boolean fromGithub = "GITHUB".equals(ctx.params().get("source"));
      if (fromGithub) {
        ctx.message("Downloading from GitHub…");
        ArchiveStore.Stored stored =
            github.download(
                (String) ctx.params().get("owner"),
                (String) ctx.params().get("repo"),
                (String) ctx.params().get("commitSha"),
                archive);
        projects.setArchiveSha256(projectId, stored.sha256());
        ctx.counter("bytesDownloaded", stored.bytes());
      }
      ctx.throwIfCancelled();
      ctx.message("Extracting files safely…");
      SafeZipExtractor.Report report =
          extractor.extract(
              archive,
              workspace.sourceDir(projectId),
              new SafeZipExtractor.Limits(
                  properties.maxUncompressedBytes(),
                  properties.maxEntries(),
                  properties.maxCompressionRatio(),
                  properties.ratioCheckAfterBytes(),
                  workspace.caseInsensitive()),
              fromGithub,
              (done, total, bytes) -> {
                if (done % 200 == 0 || done == total) {
                  ctx.throwIfCancelled();
                  ctx.counter("entriesDone", done);
                  ctx.counter("entriesTotal", total);
                  ctx.progress((double) done / Math.max(total, 1));
                }
              });
      Files.deleteIfExists(archive);
      ctx.counter("filesExtracted", report.files());
      List<DiagnosticRecord> findings = new ArrayList<>();
      for (SafeZipExtractor.Finding f : report.findings()) {
        findings.add(
            new DiagnosticRecord(
                null,
                "EXTRACTING",
                f.severity(),
                f.code(),
                f.message() + " (" + f.path() + ")",
                null));
      }
      projects.addDiagnostics(
          projectId, ctx.jobId(), findings); // archive-level, no file rows needed
      long skipped = report.findings().stream().filter(f -> f.code().endsWith("_SKIPPED")).count();
      if (skipped > 0) {
        ctx.warn(skipped + " link(s) or special file(s) were skipped");
      }
    }

    @Override
    public void aborted(JobContext ctx, Throwable cause, boolean cancelled) {
      cleanup(projects, workspace, ctx.projectId());
    }
  }

  /** SCANNING, plus finalising the project once every later stage succeeded. */
  @Component
  static class ScanStage implements JobStage {
    private final Projects projects;
    private final Workspace workspace;
    private final FileInventory inventory;
    private final ApplicationEventPublisher events;

    ScanStage(
        Projects projects,
        Workspace workspace,
        IngestionProperties properties,
        SecretScanner scanner,
        ApplicationEventPublisher events) {
      this.projects = projects;
      this.workspace = workspace;
      this.inventory = new FileInventory(properties, scanner);
      this.events = events;
    }

    @Override
    public JobType jobType() {
      return JobType.IMPORT_PIPELINE;
    }

    @Override
    public String name() {
      return "SCANNING";
    }

    @Override
    public int order() {
      return 20;
    }

    @Override
    public void run(JobContext ctx) throws Exception {
      UUID projectId = ctx.projectId();
      ctx.message("Listing files and checking for secrets…");
      @SuppressWarnings("unchecked")
      List<String> focus = (List<String>) ctx.params().getOrDefault("focusPaths", List.of());
      FileInventory.Result result =
          inventory.scan(
              workspace.sourceDir(projectId),
              focus,
              done -> {
                if (done % 200 == 0) {
                  ctx.throwIfCancelled();
                  ctx.counter("filesScanned", done);
                }
              });
      ctx.throwIfCancelled();
      if (!projects.saveInventory(
          projectId,
          ctx.jobId(),
          "SCANNING",
          result.files(),
          result.diagnostics(),
          result.languages(),
          result.totalBytes())) {
        log.info("Project {} was deleted during import; stopping", projectId);
        throw new com.codementor.jobs.JobCancelledException();
      }
      long files = result.files().stream().filter(f -> f.kind() == FileRecord.Kind.FILE).count();
      long sensitive = result.files().stream().filter(f -> f.sensitiveReason() != null).count();
      long ignored =
          result.files().stream()
              .filter(f -> f.ignoreReason() != null && f.kind() == FileRecord.Kind.FILE)
              .count();
      ctx.counter("filesTotal", files);
      ctx.counter("sensitiveFiles", sensitive);
      ctx.counter("ignoredFiles", ignored);
      if (sensitive > 0) {
        ctx.warn(sensitive + " sensitive file(s) detected: content hidden and excluded from AI");
      }
      ctx.progress(1.0);
      events.publishEvent(new ProjectSourceReady(projectId, ctx.jobId()));
    }

    @Override
    public void aborted(JobContext ctx, Throwable cause, boolean cancelled) {
      cleanup(projects, workspace, ctx.projectId());
    }

    @Override
    public void afterAll(JobContext ctx) {
      projects.setStatus(ctx.projectId(), ProjectStatus.READY);
      ctx.progress(1.0);
      ctx.message("Import complete");
      ctx.result("PROJECT", ctx.projectId());
    }
  }
}
