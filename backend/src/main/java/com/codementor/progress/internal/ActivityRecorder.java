package com.codementor.progress.internal;

import com.codementor.shared.LearningActivity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Records learning activity into history and the study session (FR-111, P9-02). Runs after the
 * learner's action has committed, in its own transaction; a failure here is logged and never undoes
 * or fails the action itself.
 */
@Component
class ActivityRecorder {

  private static final Logger log = LoggerFactory.getLogger(ActivityRecorder.class);

  private final ProgressRepository repository;
  private final TransactionTemplate tx;

  ActivityRecorder(ProgressRepository repository, PlatformTransactionManager transactions) {
    this.repository = repository;
    this.tx = new TransactionTemplate(transactions);
    this.tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
  }

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
  void on(LearningActivity activity) {
    try {
      tx.executeWithoutResult(s -> record(activity));
    } catch (RuntimeException e) {
      log.warn(
          "Could not record learning activity {} for project {}: {}",
          activity.type(),
          activity.projectId(),
          e.toString());
    }
  }

  void record(LearningActivity activity) {
    var session = repository.touchSession(activity.userId(), activity.projectId());
    repository.insertEvent(activity, session);
  }
}
