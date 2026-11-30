package com.codementor.learning;

import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * Lesson state of a topic, provided by the lesson module (which depends on learning, so learning
 * can't call it directly: dependency inversion keeps modules acyclic).
 */
public interface LessonStates {

  /** {@code exists}: a READY lesson; {@code stale}: made with an older prompt or index. */
  record State(boolean exists, @Nullable Integer version, boolean stale) {}

  State of(UUID topicId);
}
