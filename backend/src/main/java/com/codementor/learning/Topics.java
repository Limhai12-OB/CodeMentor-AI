package com.codementor.learning;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * Topics of learning paths for other modules (lessons, later assessment and progress): what a
 * lesson needs to know about its topic, topic status, and path order.
 */
public interface Topics {

  /** A topic anchor resolved against the current analysis ({@code valid} as in the topic view). */
  record Anchor(
      UUID fileId,
      String path,
      int startLine,
      int endLine,
      @Nullable String symbol,
      boolean valid) {}

  /** Everything a lesson is generated from (LESSON_GENERATION.md §4.1). */
  record TopicContext(
      UUID topicId,
      UUID projectId,
      UUID pathId,
      boolean pathActive,
      String title,
      @Nullable String description,
      String difficulty,
      int estMinutes,
      List<String> objectives,
      List<String> conceptLabels,
      List<String> conceptKeys,
      List<String> prerequisiteTitles,
      List<Anchor> anchors,
      boolean generalConcept,
      String learnerLevel,
      String status) {}

  /** A topic of a path, in path order (lesson lists). */
  record TopicItem(UUID topicId, String title, String moduleTitle, String status) {}

  /** Status after a change (topic progress, FR-058). */
  record Progress(UUID topicId, String status, String source) {}

  /**
   * A topic of the active path with what progress needs for summaries and recommendations
   * (ASSESSMENT_ENGINE.md §7.1).
   *
   * @param anchorFanIn incoming references to the topic's anchored symbols (project importance)
   */
  record PathTopic(
      UUID topicId,
      String title,
      UUID moduleId,
      String moduleTitle,
      String status,
      String difficulty,
      boolean optional,
      boolean generalConcept,
      List<String> conceptKeys,
      List<UUID> prerequisiteIds,
      java.time.@org.jspecify.annotations.Nullable Instant completedAt,
      int anchorFanIn) {}

  /** The learner's active path, topics in path order. */
  record ActivePath(UUID pathId, String learnerLevel, List<PathTopic> topics) {}

  Optional<ActivePath> activePath(UUID projectId, UUID userId);

  /** Display labels of concept keys (catalogue and foundational concepts). */
  java.util.Map<String, String> conceptLabels();

  /** Titles of topics by id, including topics of archived paths; unknown ids are left out. */
  java.util.Map<UUID, String> titles(java.util.Collection<UUID> topicIds);

  /** Deletes the learner's topic statuses in every path of the project (FR-118 reset). */
  void resetProgress(UUID projectId, UUID userId);

  Optional<TopicContext> context(UUID topicId, UUID userId);

  /**
   * Sets the status with source AUTO; only moves forward (NOT_STARTED → IN_PROGRESS → COMPLETED).
   */
  Progress advance(UUID topicId, UUID userId, String status);

  /** The next topic after this one in path order that isn't completed or skipped, or empty. */
  Optional<UUID> next(UUID topicId, UUID userId);

  /** Topics of the active path of a project for this learner, in path order. */
  List<TopicItem> activePathTopics(UUID projectId, UUID userId);
}
