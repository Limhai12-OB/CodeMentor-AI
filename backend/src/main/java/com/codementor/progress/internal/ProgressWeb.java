package com.codementor.progress.internal;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Progress API shapes (API_CONTRACTS.md §9). */
final class ProgressWeb {

  private ProgressWeb() {}

  record Overall(int completed, int total, int percent) {}

  /** Distinct schema name: learning already has a {@code ModuleProgress}. */
  @Schema(name = "ProgressModule")
  record ModuleProgress(UUID moduleId, String title, int completed, int total) {}

  /** Percentages only for countable facts (topics), never for knowledge (UX_SPECIFICATION §6). */
  record ProgressSummary(
      @Nullable UUID pathId,
      Overall overall,
      List<ModuleProgress> modules,
      int quizzesTaken,
      @Nullable Instant lastActivityAt,
      @Schema(description = "Active study time over the last 7 days (informational)")
          long timeThisWeekSeconds) {}

  record ConceptMastery(
      String key,
      String label,
      @Schema(allowableValues = {"NOT_ENOUGH_DATA", "NEEDS_REVIEW", "DEVELOPING", "STRONG"})
          String band,
      @Schema(description = "Approximate; shown only in details, labelled \"estimate\"")
          @Nullable Double estimate,
      int evidenceCount,
      int aiEvaluatedCount,
      int disputedExcluded,
      @Nullable Instant lastEvidenceAt,
      List<UUID> topicIds) {}

  record Thresholds(double strong, double needsReview, int minEvidence) {}

  record MasteryView(List<ConceptMastery> concepts, Thresholds thresholds, String disclaimer) {}

  record Ref(String type, UUID id) {}

  record HistoryEntry(
      UUID id,
      @Schema(
              allowableValues = {
                "LESSON_OPENED",
                "LESSON_COMPLETED",
                "EXPLANATION_REQUESTED",
                "QUIZ_ATTEMPTED",
                "TOPIC_STATUS_CHANGED",
                "PATH_GENERATED",
                "HINT_USED",
                "ANSWER_DISPUTED"
              })
          String type,
      String title,
      Ref ref,
      @Nullable UUID topicId,
      @Nullable UUID sessionId,
      Map<String, Object> payload,
      Instant createdAt) {}

  record SessionView(
      UUID id, Instant startedAt, @Nullable Instant endedAt, int activeSeconds, int eventCount) {}

  record Reason(
      @Schema(allowableValues = {"NEXT_IN_PATH", "PREREQS_DONE", "WEAK_CONCEPT", "STALE"})
          String code,
      Map<String, Object> facts) {}

  record Recommendation(
      @Schema(allowableValues = {"NEXT_TOPIC", "REVIEW_WEAK_CONCEPT", "REVISIT_STALE_TOPIC"})
          String kind,
      UUID topicId,
      String title,
      List<Reason> reasons,
      String reasonText,
      @Nullable String coachNote) {}

  /** Distinct schema name: the AI settings reset already has a {@code ResetInput}. */
  @Schema(name = "ProgressResetInput")
  record ResetInput(@NotBlank String confirmName) {}

  /**
   * S1 › Continue learning. {@code reason}: IN_PROGRESS (a lesson you opened and haven't finished),
   * NEXT_TOPIC (the next open topic of your most recent project) or NO_PATH (a ready project
   * without a learning path yet; topic fields are null).
   */
  record ContinueLearning(
      UUID projectId,
      String projectName,
      @Schema(allowableValues = {"IN_PROGRESS", "NEXT_TOPIC", "NO_PATH"}) String reason,
      @Nullable UUID topicId,
      @Nullable String topicTitle,
      @Nullable String moduleTitle) {}

  record DashboardRecommendation(
      UUID projectId, String projectName, Recommendation recommendation) {}

  record ProjectProgress(UUID projectId, String projectName, int completed, int total) {}

  record DashboardActivity(UUID projectId, String projectName, HistoryEntry entry) {}

  record DashboardView(
      @Nullable ContinueLearning continueLearning,
      List<DashboardRecommendation> recommendations,
      List<ProjectProgress> progress,
      List<DashboardActivity> recentActivity) {}
}
