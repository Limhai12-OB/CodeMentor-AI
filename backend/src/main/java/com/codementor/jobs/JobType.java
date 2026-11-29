package com.codementor.jobs;

/**
 * Kinds of background work (DATABASE_DESIGN.md §3.3). A type can only be submitted once a module
 * provides a {@link JobHandler} for it.
 */
public enum JobType {
  IMPORT_PIPELINE,
  REANALYZE,
  REINDEX,
  GENERATE_PATH,
  GENERATE_LESSON_PREFETCH,
  GENERATE_QUIZ,
  GRADE_ATTEMPT
}
