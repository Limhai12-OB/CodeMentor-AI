package com.codementor.jobs;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * Full job status (API_CONTRACTS.md §11.1). The single status contract for long-running work.
 *
 * @param progress 0..1, or {@code null} when not measurable
 * @param error stable error {@code code}, {@code title} and user-safe {@code detail}, when failed
 * @param etaMs estimated remaining time, once at least 10% is done
 */
public record JobView(
    UUID id,
    JobType type,
    JobStatus status,
    @Nullable UUID projectId,
    @Nullable String stage,
    @Nullable Double progress,
    Map<String, Long> counters,
    @Nullable String message,
    @Nullable Map<String, String> error,
    boolean resumable,
    Instant createdAt,
    Instant updatedAt,
    long elapsedMs,
    @Nullable Long etaMs,
    @Nullable ResultRef resultRef) {

  /** Resource produced by a successful job, e.g. {@code LEARNING_PATH}. */
  public record ResultRef(String type, UUID id) {}

  public JobRef ref() {
    return new JobRef(id, type, status);
  }
}
