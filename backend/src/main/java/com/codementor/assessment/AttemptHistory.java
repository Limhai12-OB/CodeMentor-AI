package com.codementor.assessment;

import java.util.UUID;

/** A learner's quiz attempts in a project, for progress summaries and the reset (FR-118). */
public interface AttemptHistory {

  /** Submitted attempts (graded or waiting for grading). */
  int quizzesTaken(UUID projectId, UUID userId);

  /** Deletes the learner's attempts (answers and evaluations cascade); quizzes stay. */
  void deleteAll(UUID projectId, UUID userId);
}
