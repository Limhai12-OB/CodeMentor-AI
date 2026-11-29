package com.codementor.jobs;

import java.util.Map;
import java.util.UUID;

/**
 * Handed to a {@link JobHandler} while it runs. Progress updates are persisted (throttled) and
 * streamed to subscribers. Handlers must call {@link #throwIfCancelled()} between units of work
 * (files, batches, stages) so cancellation is cooperative and prompt.
 */
public interface JobContext {

  UUID jobId();

  /** The job's type (a stage can run in several types, e.g. IMPORT_PIPELINE and REANALYZE). */
  JobType type();

  /** Project the job belongs to, or {@code null} for global jobs. */
  UUID projectId();

  /** Immutable parameters supplied at submission. */
  Map<String, Object> params();

  /** Checkpoint saved by a previous run, empty on the first run. */
  Map<String, Object> resumeState();

  /** Enters a new stage (persisted immediately, logged as a job event). */
  void stage(String stage);

  /** Sets overall progress in [0, 1], or {@code null} if not measurable. */
  void progress(Double fraction);

  /** Sets a named counter, e.g. {@code filesDone}. */
  void counter(String name, long value);

  /** Short user-facing status message (no file contents). */
  void message(String message);

  /** Records a non-fatal warning shown in the job log. */
  void warn(String message);

  /** Saves a checkpoint used if the job is resumed after interruption. */
  void checkpoint(Map<String, Object> resumeState);

  /** Declares the resource produced by this job. */
  void result(String type, UUID id);

  /** Throws {@link JobCancelledException} if cancellation was requested. */
  void throwIfCancelled();
}
