package com.codementor.jobs;

/**
 * Executes one {@link JobType}. Implemented by feature modules as Spring beans. Throwing {@link
 * com.codementor.shared.ApiException} fails the job with that error code; any other exception fails
 * it with {@code INTERNAL_ERROR}.
 */
public interface JobHandler {

  JobType type();

  void run(JobContext context) throws Exception;

  /**
   * Whether an interrupted or failed job of this type may be resumed (using {@link
   * JobContext#resumeState()}). Handlers that return {@code true} must be idempotent per unit of
   * work.
   */
  default boolean resumable() {
    return false;
  }
}
