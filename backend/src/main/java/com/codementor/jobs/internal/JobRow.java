package com.codementor.jobs.internal;

import com.codementor.jobs.JobStatus;
import com.codementor.jobs.JobType;
import com.codementor.jobs.JobView;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** Persistent state of one job (table {@code job}). */
record JobRow(
    UUID id,
    UUID projectId,
    JobType type,
    JobStatus status,
    String stage,
    Double progress,
    Map<String, Long> counters,
    Map<String, Long> stageTimings,
    String message,
    String errorCode,
    String errorDetail,
    String errorHint,
    boolean cancelRequested,
    Map<String, Object> params,
    Map<String, Object> resumeState,
    String resultType,
    UUID resultId,
    Instant createdAt,
    Instant startedAt,
    Instant updatedAt,
    Instant finishedAt) {

  JobView toView(Instant now, boolean resumable) {
    Instant end = finishedAt != null ? finishedAt : now;
    long elapsed = startedAt == null ? 0 : Math.max(0, Duration.between(startedAt, end).toMillis());
    Long eta = null;
    if (status == JobStatus.RUNNING && progress != null && progress >= 0.1 && progress < 1.0) {
      eta = (long) (elapsed * (1 - progress) / progress);
    }
    Map<String, String> error = null;
    if (errorCode != null) {
      error = new LinkedHashMap<>();
      error.put("code", errorCode);
      error.put("detail", errorDetail);
      if (errorHint != null) {
        error.put("hint", errorHint);
      }
    }
    return new JobView(
        id,
        type,
        status,
        projectId,
        stage,
        progress,
        counters,
        message,
        error,
        resumable && (status == JobStatus.INTERRUPTED || status == JobStatus.FAILED),
        createdAt,
        updatedAt,
        elapsed,
        eta,
        resultType == null ? null : new JobView.ResultRef(resultType, resultId));
  }
}
