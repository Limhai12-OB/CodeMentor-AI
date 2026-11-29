package com.codementor.learning.internal;

import com.codementor.jobs.JobRef;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Request/response records of the learning APIs (API_CONTRACTS.md §7). */
final class LearningWeb {

  private LearningWeb() {}

  @Schema(name = "Familiarity")
  record Familiarity(
      @NotNull @Size(min = 1, max = 100) String technology,
      @NotNull @Pattern(regexp = "NONE|BASIC|COMFORTABLE") String rating) {}

  @Schema(name = "LearnerProfile")
  record LearnerProfile(
      @Schema(allowableValues = {"BEGINNER", "INTERMEDIATE", "ADVANCED"}) String level,
      List<Familiarity> familiarity,
      @Nullable String goal,
      List<String> focusPaths,
      @Schema(description = "Read-only: technologies detected by analysis")
          List<String> detectedTechnologies) {}

  @Schema(name = "LearnerProfileInput")
  record LearnerProfileInput(
      @NotNull @Pattern(regexp = "BEGINNER|INTERMEDIATE|ADVANCED") String level,
      @Nullable @Size(max = 30) List<@Valid Familiarity> familiarity,
      @Nullable @Size(max = 300) String goal,
      @Nullable @Size(max = 10) List<@Size(max = 300) String> focusPaths) {}

  @Schema(name = "GeneratePathInput")
  record GeneratePathInput(@Nullable Boolean replaceActive) {}

  @Schema(name = "PathGenerationStarted")
  record PathStarted(JobRef job, UUID pathId) {}

  @Schema(name = "LearningPathSummary")
  record PathSummary(
      UUID id,
      @Schema(allowableValues = {"GENERATING", "ACTIVE", "ARCHIVED", "FAILED"}) String status,
      @Nullable String goal,
      Instant createdAt,
      @Nullable Instant activatedAt,
      @Nullable Instant archivedAt,
      int moduleCount,
      int topicCount,
      int completedTopics,
      @Nullable String model,
      @Nullable UUID generationJobId) {}

  @Schema(name = "LearningPathDetail")
  record PathDetail(
      UUID id,
      @Schema(allowableValues = {"GENERATING", "ACTIVE", "ARCHIVED", "FAILED"}) String status,
      @Nullable String goal,
      Instant createdAt,
      @Nullable Instant activatedAt,
      @Nullable Instant archivedAt,
      int moduleCount,
      int topicCount,
      int completedTopics,
      @Nullable String model,
      int estMinutesRemaining,
      @Nullable UUID recommendedTopicId,
      List<ModuleView> modules) {}

  @Schema(name = "ModuleProgress")
  record Progress(int completed, int total) {}

  @Schema(name = "ModuleView")
  record ModuleView(
      UUID id,
      UUID pathId,
      int position,
      String title,
      @Nullable String summary,
      Progress progress,
      List<TopicSummary> topics) {}

  @Schema(name = "TopicSummary")
  record TopicSummary(
      UUID id,
      UUID moduleId,
      int position,
      String title,
      @Schema(allowableValues = {"BEGINNER", "INTERMEDIATE", "ADVANCED"}) String difficulty,
      int estMinutes,
      boolean optional,
      boolean generalConcept,
      @Schema(allowableValues = {"NOT_STARTED", "IN_PROGRESS", "COMPLETED", "SKIPPED"})
          String status,
      boolean prerequisitesMet,
      boolean recommended,
      List<UUID> prerequisiteIds) {}

  @Schema(name = "TopicAnchorView")
  record AnchorView(
      UUID fileId,
      String path,
      int startLine,
      int endLine,
      @Nullable String symbol,
      @Nullable String note,
      boolean valid) {}

  @Schema(name = "TopicLessonState")
  record LessonState(boolean exists, @Nullable Integer version, boolean stale) {}

  @Schema(name = "TopicPracticeState")
  record PracticeState(int quizzes, @Nullable String bestBand) {}

  @Schema(name = "TopicView")
  record TopicView(
      UUID id,
      UUID moduleId,
      UUID pathId,
      int position,
      String title,
      @Schema(allowableValues = {"BEGINNER", "INTERMEDIATE", "ADVANCED"}) String difficulty,
      int estMinutes,
      boolean optional,
      boolean generalConcept,
      @Schema(allowableValues = {"NOT_STARTED", "IN_PROGRESS", "COMPLETED", "SKIPPED"})
          String status,
      boolean prerequisitesMet,
      boolean recommended,
      @Nullable String description,
      List<String> objectives,
      List<String> concepts,
      List<TopicSummary> prerequisites,
      List<TopicSummary> requiredBy,
      List<AnchorView> anchors,
      LessonState lesson,
      PracticeState practice,
      boolean readOnly) {}

  @Schema(name = "TopicProgressInput")
  record ProgressInput(
      @NotNull @Pattern(regexp = "NOT_STARTED|IN_PROGRESS|COMPLETED|SKIPPED") String status) {}

  @Schema(name = "TopicProgressView")
  record ProgressView(
      UUID topicId,
      String status,
      @Schema(allowableValues = {"AUTO", "MANUAL"}) String source,
      @Nullable Instant firstOpenedAt,
      @Nullable Instant completedAt,
      Instant updatedAt) {}
}
