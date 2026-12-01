package com.codementor.assessment;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Graded answers of a learner in a project, as evidence for mastery estimates (ASSESSMENT_ENGINE.md
 * §6, FR-114). Only GRADED answers are returned; pending ones aren't evidence yet.
 */
public interface GradedAnswers {

  /**
   * @param concepts concept keys the question is tagged with
   * @param score 0, 0.5 or 1
   * @param confidence HIGH, MEDIUM or LOW (deterministic grades are HIGH)
   * @param aiEvaluated graded by the model (rubric) rather than by code
   * @param disputed the learner disputes the grade; it then carries no weight
   * @param gradedAt when the final grade was given
   */
  record Evidence(
      UUID answerId,
      List<String> concepts,
      double score,
      String confidence,
      boolean aiEvaluated,
      boolean disputed,
      Instant gradedAt) {}

  List<Evidence> evidence(UUID projectId, UUID userId);
}
