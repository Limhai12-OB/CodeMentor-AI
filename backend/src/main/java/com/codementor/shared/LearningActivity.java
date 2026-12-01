package com.codementor.shared;

import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * Published by the lesson, learning, explanation and assessment modules when a learner does
 * something worth keeping in their history (FR-111, DATABASE_DESIGN.md §8.8). The progress module
 * records it after the publishing transaction commits; recording never fails the learner's action.
 *
 * <p>One event type instead of one record per action keeps the progress module's dependencies to
 * the shared kernel for history; the {@link Type} values match the {@code learning_event.type}
 * check constraint.
 *
 * @param refType what {@code refId} points to (LESSON, TOPIC, EXPLANATION, CHAT, ATTEMPT, PATH,
 *     QUESTION). Polymorphic: no foreign key, so history survives regeneration
 * @param payload small metadata (≤ 2 KB serialized), e.g. a score; never learner text
 */
public record LearningActivity(
    Type type,
    UUID projectId,
    UUID userId,
    @Nullable UUID topicId,
    String refType,
    UUID refId,
    Map<String, Object> payload) {

  public enum Type {
    LESSON_OPENED,
    LESSON_COMPLETED,
    EXPLANATION_REQUESTED,
    QUIZ_ATTEMPTED,
    TOPIC_STATUS_CHANGED,
    PATH_GENERATED,
    HINT_USED,
    ANSWER_DISPUTED
  }

  public LearningActivity {
    payload = Map.copyOf(payload);
  }
}
