package com.codementor.project.internal;

import com.codementor.project.ProjectDeleted;
import com.codementor.workspace.Workspace;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/** Deletes a project's files once its rows are gone (DATABASE_DESIGN.md §4.1 "Deletion"). */
@Component
class WorkspaceCleanup {

  private final Workspace workspace;

  WorkspaceCleanup(Workspace workspace) {
    this.workspace = workspace;
  }

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
  void on(ProjectDeleted event) {
    workspace.delete(event.projectId());
  }
}
