package com.codementor.progress.internal;

import com.codementor.shared.LearningActivity;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Recomputes mastery when the evidence changes: a quiz is graded (also when pending grading ends)
 * or a grade is disputed or un-disputed (P9-03, AC-QZ-06). After commit, in its own transaction; a
 * failure is logged and the estimate is recomputed on the next change or read.
 */
@Component
class MasteryUpdater {

  private static final Logger log = LoggerFactory.getLogger(MasteryUpdater.class);
  static final Set<LearningActivity.Type> TRIGGERS =
      Set.of(LearningActivity.Type.QUIZ_ATTEMPTED, LearningActivity.Type.ANSWER_DISPUTED);

  private final MasteryService mastery;
  private final TransactionTemplate tx;

  MasteryUpdater(MasteryService mastery, PlatformTransactionManager transactions) {
    this.mastery = mastery;
    this.tx = new TransactionTemplate(transactions);
    this.tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
  }

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
  void on(LearningActivity activity) {
    if (!TRIGGERS.contains(activity.type())) return;
    try {
      tx.executeWithoutResult(s -> mastery.recompute(activity.projectId(), activity.userId()));
    } catch (RuntimeException e) {
      log.warn(
          "Could not recompute mastery for project {}: {}", activity.projectId(), e.toString());
    }
  }
}
