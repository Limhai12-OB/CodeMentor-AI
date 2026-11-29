package com.codementor.jobs;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Public API of the jobs module. */
public interface Jobs {

  /**
   * Persists a job as {@code QUEUED} and schedules it on the bounded pipeline executor.
   *
   * @throws com.codementor.shared.ApiException if no handler exists for the type
   */
  JobRef submit(JobType type, UUID projectId, Map<String, Object> params);

  Optional<JobView> find(UUID jobId);

  /** Most recent jobs (max 100), optionally only active ones and/or for one project. */
  List<JobView> list(boolean activeOnly, UUID projectId);

  /** Requests cancellation. Idempotent: terminal jobs are returned unchanged. */
  JobView cancel(UUID jobId);

  /** Re-queues an interrupted or failed job whose handler supports resuming. */
  JobView resume(UUID jobId);
}
