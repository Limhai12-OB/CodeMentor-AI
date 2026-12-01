package com.codementor.progress.internal;

import com.codementor.assessment.GradedAnswers;
import com.codementor.assessment.WeakConcepts;
import com.codementor.progress.internal.MasteryCalculator.Mastery;
import java.time.Clock;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** Weak concepts from the current mastery estimates (FR-099, FR-115), weakest first. */
@Component
class DefaultWeakConcepts implements WeakConcepts {

  private final GradedAnswers answers;
  private final Clock clock;

  DefaultWeakConcepts(GradedAnswers answers, Clock clock) {
    this.answers = answers;
    this.clock = clock;
  }

  @Override
  public List<String> weakConcepts(UUID projectId, UUID userId) {
    return MasteryCalculator.compute(answers.evidence(projectId, userId), clock.instant()).stream()
        .filter(m -> m.band().equals("NEEDS_REVIEW") || m.band().equals("DEVELOPING"))
        .sorted(
            Comparator.comparingDouble((Mastery m) -> m.score()).thenComparing(Mastery::conceptKey))
        .map(Mastery::conceptKey)
        .toList();
  }
}
