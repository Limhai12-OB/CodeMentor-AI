package com.codementor.jobs.internal;

import com.codementor.jobs.JobCancelledException;
import com.codementor.jobs.JobHandler;
import com.codementor.jobs.JobRef;
import com.codementor.jobs.JobStage;
import com.codementor.jobs.JobStatus;
import com.codementor.jobs.JobType;
import com.codementor.jobs.JobView;
import com.codementor.jobs.Jobs;
import com.codementor.shared.ApiException;
import com.codementor.shared.CodeMentorProperties;
import com.codementor.shared.Correlation;
import com.codementor.shared.ErrorCode;
import com.codementor.shared.UnhandledErrorOccurred;
import java.time.Clock;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

/**
 * Runs pipeline jobs (import, re-analysis, re-index) on a bounded pipeline executor (default one at
 * a time, keeping memory predictable on a laptop) and AI generation jobs (learning paths, quizzes,
 * grading, prefetch) on their own single-thread executor, so a long embedding run never queues a
 * path generation behind it (BACKEND_ARCHITECTURE.md §6; LLM concurrency stays bounded by the
 * generation gate). Job state lives in the database, so status survives restarts; in-flight jobs
 * become {@code INTERRUPTED} at the next startup ({@link JobRecovery}).
 */
@Service
class JobManager implements Jobs, DisposableBean {

  private static final Logger log = LoggerFactory.getLogger(JobManager.class);

  private final JobRepository repository;
  private final JobBroadcaster broadcaster;
  private final ApplicationEventPublisher events;
  private final Clock clock;
  private final Map<JobType, JobHandler> handlers = new EnumMap<>(JobType.class);
  private final ExecutorService executor;
  private final ExecutorService generationExecutor;

  /** Jobs that process repository content; everything else is an AI generation job. */
  static final java.util.Set<JobType> PIPELINE =
      java.util.Set.of(JobType.IMPORT_PIPELINE, JobType.REANALYZE, JobType.REINDEX);

  JobManager(
      JobRepository repository,
      JobBroadcaster broadcaster,
      ApplicationEventPublisher events,
      List<JobHandler> handlerBeans,
      List<JobStage> stageBeans,
      CodeMentorProperties properties,
      Clock clock) {
    this.repository = repository;
    this.broadcaster = broadcaster;
    this.events = events;
    this.clock = clock;
    for (JobHandler handler : handlerBeans) {
      JobHandler previous = handlers.put(handler.type(), handler);
      if (previous != null) {
        throw new IllegalStateException("Two handlers for job type " + handler.type());
      }
    }
    // Types built from stages contributed by several modules run as one staged job.
    Map<JobType, List<JobStage>> byType = new EnumMap<>(JobType.class);
    for (JobStage stage : stageBeans) {
      for (JobType type : stage.jobTypes()) {
        byType.computeIfAbsent(type, t -> new java.util.ArrayList<>()).add(stage);
      }
    }
    byType.forEach((type, stages) -> {
      if (handlers.containsKey(type)) {
        throw new IllegalStateException("Job type " + type + " has both a handler and stages");
      }
      handlers.put(type, new StagedJobHandler(type, stages));
    });
    this.executor =
        Executors.newFixedThreadPool(
            properties.jobs().pipelineConcurrency(), namedThreads("job-pipeline-"));
    this.generationExecutor = Executors.newSingleThreadExecutor(namedThreads("job-generation-"));
    broadcaster.setSnapshotSource(id -> find(id).orElse(null));
  }

  @Override
  public JobRef submit(JobType type, UUID projectId, Map<String, Object> params) {
    if (!handlers.containsKey(type)) {
      throw new IllegalArgumentException("No handler registered for job type " + type);
    }
    JobRow row = repository.insert(type, projectId, params == null ? Map.of() : params);
    schedule(row.id(), row.type());
    return new JobRef(row.id(), row.type(), row.status());
  }

  @Override
  public Optional<JobView> find(UUID jobId) {
    return repository.findById(jobId).map(this::view);
  }

  @Override
  public List<JobView> list(boolean activeOnly, UUID projectId) {
    return repository.list(activeOnly, projectId).stream().map(this::view).toList();
  }

  @Override
  public JobView cancel(UUID jobId) {
    JobRow before = require(jobId);
    if (repository.requestCancel(jobId) > 0) {
      repository.appendEvent(jobId, "INFO", before.stage(), "Cancellation requested");
      JobView after = view(require(jobId));
      if (after.status() == JobStatus.CANCELLED) {
        broadcaster.publishTerminal(after); // was still queued
      } else {
        broadcaster.publishSnapshot(jobId, "progress");
      }
      return after;
    }
    return view(before);
  }

  @Override
  public JobView resume(UUID jobId) {
    JobRow row = require(jobId);
    JobHandler handler = handlers.get(row.type());
    if (handler == null || !handler.resumable() || repository.requeue(jobId) == 0) {
      throw new ApiException(
          ErrorCode.JOB_NOT_RESUMABLE,
          "This job can't be resumed. Start it again instead.",
          null,
          Map.of("status", row.status().name()));
    }
    repository.appendEvent(jobId, "INFO", row.stage(), "Resumed");
    schedule(jobId, require(jobId).type());
    return view(require(jobId));
  }

  private void schedule(UUID jobId, JobType type) {
    String correlationId = Correlation.current();
    (PIPELINE.contains(type) ? executor : generationExecutor)
        .execute(() -> execute(jobId, correlationId));
  }

  void execute(UUID jobId, String correlationId) {
    MDC.put("jobId", jobId.toString());
    if (correlationId != null) {
      MDC.put(Correlation.MDC_KEY, correlationId);
    }
    try {
      JobRow row = repository.findById(jobId).orElse(null);
      if (row == null || row.status() != JobStatus.QUEUED) {
        return; // cancelled while queued, or deleted
      }
      JobHandler handler = handlers.get(row.type());
      repository.markRunning(jobId);
      RunningJob context = new RunningJob(require(jobId), repository, broadcaster, clock);
      broadcaster.publishSnapshot(jobId, "progress");
      JobStatus outcome;
      String errorCode = null;
      String errorDetail = null;
      String errorHint = null;
      try {
        handler.run(context);
        outcome = JobStatus.SUCCEEDED;
      } catch (JobCancelledException e) {
        outcome = JobStatus.CANCELLED;
      } catch (ApiException e) {
        outcome = JobStatus.FAILED;
        errorCode = e.code().name();
        errorDetail = e.detail();
        errorHint = e.hint();
        log.warn("Job {} ({}) failed: {}", jobId, row.type(), e.code());
      } catch (Exception e) {
        outcome = JobStatus.FAILED;
        errorCode = ErrorCode.INTERNAL_ERROR.name();
        errorDetail = "The job failed unexpectedly.";
        log.error("Job {} ({}) failed unexpectedly", jobId, row.type(), e);
        events.publishEvent(
            new UnhandledErrorOccurred(
                errorCode, correlationId, "job " + row.type(), e.getClass().getName()));
      }
      context.flush();
      repository.finish(jobId, outcome, errorCode, errorDetail, errorHint);
      repository.appendEvent(
          jobId, outcome == JobStatus.FAILED ? "ERROR" : "INFO", null, "Finished: " + outcome);
      broadcaster.publishTerminal(view(require(jobId)));
    } catch (RuntimeException e) {
      log.error("Job bookkeeping failed for {}", jobId, e);
    } finally {
      MDC.remove("jobId");
      MDC.remove(Correlation.MDC_KEY);
    }
  }

  JobView view(JobRow row) {
    JobHandler handler = handlers.get(row.type());
    return row.toView(clock.instant(), handler != null && handler.resumable());
  }

  private JobRow require(UUID jobId) {
    return repository
        .findById(jobId)
        .orElseThrow(() -> new ApiException(ErrorCode.JOB_NOT_FOUND, "No job with this ID."));
  }

  @Override
  public void destroy() {
    executor.shutdownNow();
    generationExecutor.shutdownNow();
  }

  private static ThreadFactory namedThreads(String prefix) {
    AtomicInteger counter = new AtomicInteger();
    return r -> {
      Thread t = new Thread(r, prefix + counter.incrementAndGet());
      t.setDaemon(true);
      return t;
    };
  }
}
