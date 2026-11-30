package com.codementor.learning;

import java.util.UUID;

/**
 * Practice state of a topic, provided by the assessment module (which depends on learning, so
 * learning can't call it directly: dependency inversion keeps modules acyclic).
 */
public interface PracticeStates {

  /** Number of ready quizzes for the topic. */
  int quizCount(UUID topicId);
}
