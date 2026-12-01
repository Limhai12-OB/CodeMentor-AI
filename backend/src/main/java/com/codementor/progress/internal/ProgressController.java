package com.codementor.progress.internal;

import com.codementor.progress.internal.ProgressWeb.DashboardView;
import com.codementor.progress.internal.ProgressWeb.HistoryEntry;
import com.codementor.progress.internal.ProgressWeb.MasteryView;
import com.codementor.progress.internal.ProgressWeb.ProgressSummary;
import com.codementor.progress.internal.ProgressWeb.Recommendation;
import com.codementor.progress.internal.ProgressWeb.ResetInput;
import com.codementor.progress.internal.ProgressWeb.SessionView;
import com.codementor.shared.ApiPaths;
import com.codementor.shared.CursorPage;
import com.codementor.shared.LocalUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Progress (API_CONTRACTS.md §9). */
@RestController
@Validated
@Tag(name = "Progress")
@RequestMapping(ApiPaths.V1)
class ProgressController {

  private final ProgressService service;
  private final DashboardService dashboard;

  ProgressController(ProgressService service, DashboardService dashboard) {
    this.service = service;
    this.dashboard = dashboard;
  }

  @GetMapping("/dashboard")
  @Operation(
      operationId = "getDashboard",
      summary = "Continue learning, recommendations, progress and recent activity across projects")
  DashboardView dashboard() {
    return dashboard.dashboard(LocalUser.ID);
  }

  @GetMapping("/projects/{projectId}/progress")
  @Operation(operationId = "getProgress", summary = "Topic progress, quizzes taken and study time")
  ProgressSummary summary(@PathVariable UUID projectId) {
    return service.summary(projectId, LocalUser.ID);
  }

  @GetMapping("/projects/{projectId}/progress/mastery")
  @Operation(
      operationId = "getMastery",
      summary = "Knowledge estimates per concept, as bands with their evidence")
  MasteryView mastery(@PathVariable UUID projectId) {
    return service.mastery(projectId, LocalUser.ID);
  }

  @GetMapping("/projects/{projectId}/progress/history")
  @Operation(operationId = "getHistory", summary = "Learning history, newest first")
  CursorPage<HistoryEntry> history(
      @PathVariable UUID projectId,
      @RequestParam(defaultValue = "50") @Min(1) @Max(200) int limit,
      @RequestParam(required = false) @Nullable String cursor,
      @RequestParam(required = false) @Nullable String type) {
    return service.history(projectId, LocalUser.ID, limit, cursor, type);
  }

  @GetMapping("/projects/{projectId}/progress/sessions")
  @Operation(operationId = "getSessions", summary = "Study sessions, newest first")
  CursorPage<SessionView> sessions(
      @PathVariable UUID projectId,
      @RequestParam(defaultValue = "20") @Min(1) @Max(100) int limit,
      @RequestParam(required = false) @Nullable String cursor) {
    return service.sessions(projectId, LocalUser.ID, limit, cursor);
  }

  @GetMapping("/projects/{projectId}/recommendations")
  @Operation(
      operationId = "getRecommendations",
      summary = "Up to 3 deterministic recommendations with reasons")
  List<Recommendation> recommendations(@PathVariable UUID projectId) {
    return service.recommendations(projectId, LocalUser.ID);
  }

  @PostMapping("/projects/{projectId}/progress/reset")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  @Operation(
      operationId = "resetProgress",
      summary = "Reset the learner's progress in a project (typed confirmation)")
  void reset(@PathVariable UUID projectId, @Valid @RequestBody ResetInput input) {
    service.reset(projectId, LocalUser.ID, input.confirmName());
  }
}
