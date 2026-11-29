package com.codementor.jobs;

/** Job lifecycle (BACKEND_ARCHITECTURE.md §6 state diagram). */
public enum JobStatus {
  QUEUED,
  RUNNING,
  CANCELLING,
  SUCCEEDED,
  FAILED,
  CANCELLED,
  INTERRUPTED;

  /** Finished states; the job will not change unless resumed. */
  public boolean isTerminal() {
    return this == SUCCEEDED || this == FAILED || this == CANCELLED || this == INTERRUPTED;
  }

  /** States shown in the active-jobs indicator. */
  public boolean isActive() {
    return this == QUEUED || this == RUNNING || this == CANCELLING;
  }
}
