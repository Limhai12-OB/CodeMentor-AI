package com.codementor.jobs.internal;

import com.codementor.jobs.JobView;
import com.codementor.shared.ApiException;
import com.codementor.shared.ApiPaths;
import com.codementor.shared.CursorPage;
import com.codementor.shared.ErrorCode;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/** Job status, live progress, cancel and resume (API_CONTRACTS.md §11.1). */
@RestController
@Validated
@Tag(name = "Jobs")
@RequestMapping(ApiPaths.V1 + "/jobs")
class JobsController {

  private final JobManager jobs;
  private final JobRepository repository;
  private final JobBroadcaster broadcaster;

  JobsController(JobManager jobs, JobRepository repository, JobBroadcaster broadcaster) {
    this.jobs = jobs;
    this.repository = repository;
    this.broadcaster = broadcaster;
  }

  @GetMapping
  @Operation(
      operationId = "listJobs",
      summary = "Recent jobs (max 100), optionally only active ones or for one project")
  List<JobView> list(
      @RequestParam(defaultValue = "false") boolean active,
      @RequestParam(required = false) UUID projectId) {
    return jobs.list(active, projectId);
  }

  @GetMapping("/{jobId}")
  @Operation(operationId = "getJob", summary = "Job status")
  JobView get(@PathVariable UUID jobId) {
    return jobs.find(jobId).orElseThrow(JobsController::notFound);
  }

  @GetMapping(path = "/{jobId}/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
  @Operation(
      operationId = "streamJobEvents",
      summary = "Live progress (SSE)",
      description =
          "Events: progress, stage, warning, and a terminal completed / failed / cancelled /"
              + " interrupted event. Heartbeat comments keep the connection open.")
  SseEmitter events(@PathVariable UUID jobId) {
    JobView current = jobs.find(jobId).orElseThrow(JobsController::notFound);
    return broadcaster.subscribe(current);
  }

  @GetMapping("/{jobId}/log")
  @Operation(operationId = "getJobLog", summary = "Job log (newest first, cursor-paginated)")
  CursorPage<JobLogEntry> log(
      @PathVariable UUID jobId,
      @RequestParam(defaultValue = "50") @Min(1) @Max(200) int limit,
      @RequestParam(required = false) String cursor) {
    jobs.find(jobId).orElseThrow(JobsController::notFound);
    return repository.events(
        jobId, limit, cursor == null ? null : CursorPage.Position.decode(cursor));
  }

  @PostMapping("/{jobId}/cancel")
  @ResponseStatus(HttpStatus.ACCEPTED)
  @Operation(operationId = "cancelJob", summary = "Request cancellation (idempotent)")
  JobView cancel(@PathVariable UUID jobId) {
    return jobs.cancel(jobId);
  }

  @PostMapping("/{jobId}/resume")
  @ResponseStatus(HttpStatus.ACCEPTED)
  @Operation(
      operationId = "resumeJob",
      summary = "Resume an interrupted or failed job, if its type supports it")
  JobView resume(@PathVariable UUID jobId) {
    return jobs.resume(jobId);
  }

  private static ApiException notFound() {
    return new ApiException(ErrorCode.JOB_NOT_FOUND, "No job with this ID.");
  }
}
