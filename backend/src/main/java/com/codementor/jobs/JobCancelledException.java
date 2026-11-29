package com.codementor.jobs;

/** Thrown by {@link JobContext#throwIfCancelled()}; ends the job as {@code CANCELLED}. */
public class JobCancelledException extends RuntimeException {

  public JobCancelledException() {
    super("Job cancelled", null, false, false);
  }
}
