package com.codementor.jobs;

/**
 * One stage of a multi-stage job (e.g. {@code IMPORT_PIPELINE}: EXTRACTING → SCANNING → ANALYZING →
 * INDEXING). Modules contribute stages as beans; the jobs module runs all stages of a type in
 * {@link #order()} within one job, so the user sees one progress view while each module owns its
 * stage (REPOSITORY_PROCESSING.md §1, §9). A type has either stages or a {@link JobHandler}.
 */
public interface JobStage {

  JobType jobType();

  /** All job types this stage takes part in (default: {@link #jobType()} only). */
  default java.util.Set<JobType> jobTypes() {
    return java.util.Set.of(jobType());
  }

  /** Stage name shown to the user and stored on the job (e.g. {@code ANALYZING}). */
  String name();

  /** Execution order (lower first). */
  int order();

  void run(JobContext context) throws Exception;

  /**
   * Called on the stage that failed or was cancelled, before the job ends, so the owning module can
   * clean up per its failure policy (e.g. delete a half-imported project, or mark it PARTIAL).
   */
  default void aborted(JobContext context, Throwable cause, boolean cancelled) {}

  /** Called on every stage, in order, after all stages succeeded. */
  default void afterAll(JobContext context) {}
}
