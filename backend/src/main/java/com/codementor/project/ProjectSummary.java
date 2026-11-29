package com.codementor.project;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** API_CONTRACTS.md §3.1. {@code learning} stays null until learning paths exist (Phase 5). */
@Schema(name = "ProjectSummary")
public record ProjectSummary(
    UUID id,
    String name,
    SourceType sourceType,
    ProjectStatus status,
    List<String> primaryLanguages,
    long sizeBytes,
    long diskUsageBytes,
    Instant createdAt,
    @Nullable Instant lastOpenedAt,
    @Nullable Learning learning,
    @Nullable ActiveJob activeJob) {

  @Schema(name = "ProjectLearning")
  public record Learning(int completedTopics, int totalTopics) {}
}
