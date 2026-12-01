package com.codementor.learning.internal;

import com.codementor.jobs.JobRef;
import com.codementor.jobs.JobType;
import com.codementor.jobs.JobView;
import com.codementor.jobs.Jobs;
import com.codementor.learning.internal.LearningRepository.ProfileRow;
import com.codementor.learning.internal.LearningWeb.Familiarity;
import com.codementor.learning.internal.LearningWeb.GeneratePathInput;
import com.codementor.learning.internal.LearningWeb.LearnerProfile;
import com.codementor.learning.internal.LearningWeb.LearnerProfileInput;
import com.codementor.learning.internal.LearningWeb.ModuleView;
import com.codementor.learning.internal.LearningWeb.PathDetail;
import com.codementor.learning.internal.LearningWeb.PathStarted;
import com.codementor.learning.internal.LearningWeb.PathSummary;
import com.codementor.learning.internal.LearningWeb.ProgressInput;
import com.codementor.learning.internal.LearningWeb.ProgressView;
import com.codementor.learning.internal.LearningWeb.TopicSummary;
import com.codementor.learning.internal.LearningWeb.TopicView;
import com.codementor.project.ProjectStatus;
import com.codementor.project.ProjectSummary;
import com.codementor.project.Projects;
import com.codementor.shared.ApiException;
import com.codementor.shared.ApiPaths;
import com.codementor.shared.ErrorCode;
import com.codementor.shared.LocalUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.json.JsonMapper;

/** Learner profile, learning paths, modules, topics and topic progress (API_CONTRACTS.md §7.2). */
@RestController
@Validated
@Tag(name = "Learning")
@RequestMapping(ApiPaths.V1)
class LearningController {

  private final TopicProgressWriter progress;
  private final LearningRepository repository;
  private final Projects projects;
  private final Jobs jobs;
  private final JsonMapper json;
  private final ConceptCatalogue catalogue;

  LearningController(
      LearningRepository repository,
      Projects projects,
      Jobs jobs,
      JsonMapper json,
      ConceptCatalogue catalogue,
      TopicProgressWriter progress) {
    this.progress = progress;
    this.repository = repository;
    this.projects = projects;
    this.jobs = jobs;
    this.json = json;
    this.catalogue = catalogue;
  }

  // ------------------------------------------------------------- learning links (P6-16)

  @GetMapping("/projects/{projectId}/learning-paths/active/topics/lookup")
  @Operation(
      operationId = "lookupTopics",
      summary =
          "Topics of the active path about a file, symbol or concepts (empty without an active path)")
  List<LearningRepository.TopicMatch> lookupTopics(
      @PathVariable UUID projectId,
      @RequestParam(required = false) @Size(max = 1000) String path,
      @RequestParam(required = false) UUID symbolId,
      @RequestParam(required = false) @Size(max = 10) List<@Size(max = 100) String> concept) {
    project(projectId);
    var pathId = repository.activePathId(projectId, LocalUser.ID);
    if (pathId.isEmpty()) return List.of();
    List<String> names =
        concept == null
            ? List.of()
            : concept.stream().map(String::strip).filter(c -> c.length() >= 3).toList();
    // Concept names from an explanation match catalogue keys or labels ("Transactions" →
    // spring.tx), else topic titles.
    List<String> keys = new ArrayList<>();
    for (String name : names) {
      String n = name.toLowerCase(java.util.Locale.ROOT);
      for (var c : catalogue.concepts()) {
        String label = c.label().toLowerCase(java.util.Locale.ROOT);
        if (c.key().equalsIgnoreCase(name)
            || label.equals(n)
            || label.contains(n)
            || n.contains(label)) keys.add(c.key());
      }
    }
    if (path == null && symbolId == null && names.isEmpty()) return List.of();
    return repository.lookupTopics(pathId.get(), LocalUser.ID, path, symbolId, keys, names);
  }

  // ------------------------------------------------------------------ profile (FR-051)

  @GetMapping("/projects/{projectId}/learner-profile")
  @Operation(summary = "The learner profile for this project (defaults if not set yet)")
  LearnerProfile profile(@PathVariable UUID projectId) {
    project(projectId);
    List<String> detected = repository.detectedTechnologies(projectId);
    ProfileRow row = repository.profile(projectId, LocalUser.ID).orElse(null);
    if (row == null) {
      List<Familiarity> defaults = detected.stream().map(t -> new Familiarity(t, "BASIC")).toList();
      return new LearnerProfile("INTERMEDIATE", defaults, null, List.of(), detected);
    }
    return new LearnerProfile(
        row.level(), row.familiarity(), row.goal(), row.focusPaths(), detected);
  }

  @PutMapping("/projects/{projectId}/learner-profile")
  @Operation(summary = "Save the learner profile (onboarding)")
  LearnerProfile saveProfile(
      @PathVariable UUID projectId, @Valid @RequestBody LearnerProfileInput input) {
    project(projectId);
    Map<String, Familiarity> unique = new LinkedHashMap<>();
    if (input.familiarity() != null)
      input.familiarity().forEach(f -> unique.put(f.technology().strip(), f));
    List<String> focus =
        input.focusPaths() == null
            ? List.of()
            : input.focusPaths().stream()
                .map(String::strip)
                .filter(s -> !s.isEmpty() && !s.contains(".."))
                .distinct()
                .toList();
    String goal = input.goal() == null || input.goal().isBlank() ? null : input.goal().strip();
    repository.saveProfile(
        projectId,
        LocalUser.ID,
        new ProfileRow(input.level(), goal, focus, new ArrayList<>(unique.values())));
    return profile(projectId);
  }

  // ------------------------------------------------------------------ paths (FR-053, FR-061)

  @PostMapping("/projects/{projectId}/learning-paths")
  @ResponseStatus(HttpStatus.ACCEPTED)
  @Operation(summary = "Generate a learning path (confirmation required to replace the active one)")
  PathStarted generate(
      @PathVariable UUID projectId,
      @RequestBody(required = false) @Nullable GeneratePathInput input) {
    ProjectSummary p = project(projectId);
    if (p.status() != ProjectStatus.READY && p.status() != ProjectStatus.PARTIAL) {
      throw new ApiException(
          ErrorCode.PROJECT_NOT_READY,
          "The project is " + p.status() + ".",
          "Wait until analysis has finished.");
    }
    // Embedding (REINDEX) may keep running; only jobs that change the facts or another path
    // conflict.
    List<JobView> active =
        jobs.list(true, projectId).stream().filter(j -> j.type() != JobType.REINDEX).toList();
    if (!active.isEmpty()) {
      throw new ApiException(
          ErrorCode.JOB_ALREADY_RUNNING,
          "This project already has a job running.",
          "Wait for it to finish or cancel it.",
          Map.of("job", active.getFirst()));
    }
    boolean replace = input != null && Boolean.TRUE.equals(input.replaceActive());
    if (repository.activePathId(projectId, LocalUser.ID).isPresent() && !replace) {
      throw new ApiException(
          ErrorCode.CONFIRMATION_REQUIRED,
          "This project already has a learning path.",
          "Generating a new one archives the current path (its progress is kept).");
    }
    LearnerProfile profile = profile(projectId);
    String snapshot =
        json.writeValueAsString(
            PathGenerationJob.snapshot(
                profile.level(), profile.familiarity(), profile.focusPaths(), profile.goal()));
    UUID pathId = repository.createPath(projectId, LocalUser.ID, profile.goal(), snapshot);
    JobRef job = jobs.submit(JobType.GENERATE_PATH, projectId, Map.of("pathId", pathId.toString()));
    repository.setJob(pathId, job.id());
    return new PathStarted(job, pathId);
  }

  @GetMapping("/projects/{projectId}/learning-paths")
  @Operation(summary = "Learning paths of this project (newest first)")
  List<PathSummary> paths(
      @PathVariable UUID projectId,
      @RequestParam(required = false)
          @Nullable
          @Pattern(regexp = "GENERATING|ACTIVE|ARCHIVED|FAILED")
          String status) {
    project(projectId);
    return repository.paths(projectId, LocalUser.ID, status);
  }

  @GetMapping("/projects/{projectId}/learning-paths/active")
  @Operation(summary = "The active learning path with its modules and topics")
  PathDetail active(@PathVariable UUID projectId) {
    project(projectId);
    UUID id =
        repository
            .activePathId(projectId, LocalUser.ID)
            .orElseThrow(() ->
                new ApiException(
                    ErrorCode.PATH_NOT_FOUND, "This project has no learning path yet."));
    return path(id);
  }

  @GetMapping("/learning-paths/{pathId}")
  @Operation(summary = "A learning path (archived paths are read-only)")
  PathDetail path(@PathVariable UUID pathId) {
    PathSummary s =
        repository
            .summary(pathId)
            .orElseThrow(
                () -> new ApiException(ErrorCode.PATH_NOT_FOUND, "Learning path not found."));
    return repository.detail(s, LocalUser.ID);
  }

  @GetMapping("/learning-paths/{pathId}/modules")
  @Operation(summary = "Modules of a learning path")
  List<ModuleView> modules(@PathVariable UUID pathId) {
    return path(pathId).modules();
  }

  @GetMapping("/modules/{moduleId}")
  @Operation(summary = "One module with its topics")
  ModuleView module(@PathVariable UUID moduleId) {
    UUID pathId =
        repository
            .pathOfModule(moduleId)
            .orElseThrow(() -> new ApiException(ErrorCode.MODULE_NOT_FOUND, "Module not found."));
    return path(pathId).modules().stream()
        .filter(m -> m.id().equals(moduleId))
        .findFirst()
        .orElseThrow();
  }

  @GetMapping("/learning-paths/{pathId}/topics")
  @Operation(summary = "Topics of a learning path in path order")
  List<TopicSummary> topics(
      @PathVariable UUID pathId,
      @RequestParam(required = false) @Nullable UUID moduleId,
      @RequestParam(required = false)
          @Nullable
          @Pattern(regexp = "NOT_STARTED|IN_PROGRESS|COMPLETED|SKIPPED")
          String status,
      @RequestParam(required = false) @Nullable @Pattern(regexp = "BEGINNER|INTERMEDIATE|ADVANCED")
          String difficulty) {
    return path(pathId).modules().stream()
        .filter(m -> moduleId == null || m.id().equals(moduleId))
        .flatMap(m -> m.topics().stream())
        .filter(t -> status == null || t.status().equals(status))
        .filter(t -> difficulty == null || t.difficulty().equals(difficulty))
        .toList();
  }

  @GetMapping("/topics/{topicId}")
  @Operation(summary = "A topic with objectives, prerequisites and anchors")
  TopicView topic(@PathVariable UUID topicId) {
    UUID pathId =
        repository
            .pathOfTopic(topicId)
            .orElseThrow(() -> new ApiException(ErrorCode.TOPIC_NOT_FOUND, "Topic not found."));
    String status = repository.summary(pathId).orElseThrow().status();
    return repository.topicView(topicId, LocalUser.ID, status);
  }

  @PutMapping("/topics/{topicId}/progress")
  @Operation(summary = "Set a topic's status (manual)")
  ProgressView progress(@PathVariable UUID topicId, @Valid @RequestBody ProgressInput input) {
    UUID pathId =
        repository
            .pathOfTopic(topicId)
            .orElseThrow(() -> new ApiException(ErrorCode.TOPIC_NOT_FOUND, "Topic not found."));
    String status = repository.summary(pathId).orElseThrow().status();
    if (!status.equals("ACTIVE")) {
      throw new ApiException(
          ErrorCode.CONFIRMATION_REQUIRED,
          "This learning path is archived and read-only.",
          "Open the active path instead.");
    }
    return progress.set(topicId, LocalUser.ID, input.status(), "MANUAL");
  }

  private ProjectSummary project(UUID projectId) {
    return projects
        .summary(projectId)
        .orElseThrow(() -> new ApiException(ErrorCode.PROJECT_NOT_FOUND, "Project not found."));
  }
}
