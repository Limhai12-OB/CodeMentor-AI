package com.codementor.indexing.internal;

import com.codementor.ai.EmbeddingModelChanged;
import com.codementor.project.ProjectDeleted;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/** Reacts to model changes (STALE, FR-039) and project deletion (cache purge, NFR-033). */
@Component
class IndexMaintenance {

  private static final Logger log = LoggerFactory.getLogger(IndexMaintenance.class);

  private final IndexRepository repository;

  IndexMaintenance(IndexRepository repository) {
    this.repository = repository;
  }

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
  void on(EmbeddingModelChanged event) {
    int stale = repository.markStale(event.newModel());
    log.info(
        "Embedding model changed to {}: {} index version(s) marked STALE", event.newModel(), stale);
  }

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
  void on(ProjectDeleted event) {
    repository.purgeUnreferencedCaches();
  }
}
