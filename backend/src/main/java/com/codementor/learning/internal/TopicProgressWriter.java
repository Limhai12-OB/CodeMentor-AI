package com.codementor.learning.internal;

import com.codementor.learning.internal.LearningWeb.ProgressView;
import com.codementor.shared.LearningActivity;
import java.util.Map;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * The one place a topic's status is written (FR-058). A real change is also published as {@code
 * TOPIC_STATUS_CHANGED} history (DATABASE_DESIGN.md §8.9: history lives in learning_event, not in
 * duplicated progress rows).
 */
@Component
class TopicProgressWriter {

  private final LearningRepository repository;
  private final ApplicationEventPublisher events;

  TopicProgressWriter(LearningRepository repository, ApplicationEventPublisher events) {
    this.repository = repository;
    this.events = events;
  }

  @Transactional
  ProgressView set(UUID topicId, UUID userId, String status, String source) {
    String before = repository.currentStatus(topicId, userId);
    ProgressView p = repository.upsertProgress(topicId, userId, status, source);
    if (!before.equals(p.status())) {
      UUID projectId =
          repository
              .pathRow(repository.pathOfTopic(topicId).orElseThrow())
              .orElseThrow()
              .projectId();
      events.publishEvent(
          new LearningActivity(
              LearningActivity.Type.TOPIC_STATUS_CHANGED,
              projectId,
              userId,
              topicId,
              "TOPIC",
              topicId,
              Map.of("from", before, "to", p.status(), "source", source)));
    }
    return p;
  }
}
