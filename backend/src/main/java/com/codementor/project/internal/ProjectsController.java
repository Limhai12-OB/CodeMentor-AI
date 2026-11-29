package com.codementor.project.internal;

import com.codementor.project.ProjectStatus;
import com.codementor.project.ProjectSummary;
import com.codementor.project.Projects;
import com.codementor.project.internal.ProjectRepository.Row;
import com.codementor.shared.ApiException;
import com.codementor.shared.ApiPaths;
import com.codementor.shared.ErrorCode;
import com.codementor.shared.Page;
import com.codementor.workspace.PathRules;
import com.codementor.workspace.UnsafePathException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Projects API (API_CONTRACTS.md §3.2; FR-016, FR-019). */
@RestController
@Validated
@Tag(name = "Projects")
@RequestMapping(ApiPaths.V1 + "/projects")
class ProjectsController {

  private static final Map<String, String> SORTS =
      Map.of(
          "lastOpenedAt", "last_opened_at %s NULLS LAST, created_at DESC",
          "name", "lower(name) %s",
          "createdAt", "created_at %s");

  private final ProjectRepository repository;
  private final Projects projects;

  ProjectsController(ProjectRepository repository, Projects projects) {
    this.repository = repository;
    this.projects = projects;
  }

  @GetMapping
  @Operation(operationId = "listProjects", summary = "Projects, newest activity first by default")
  Page<ProjectSummary> list(
      @RequestParam(defaultValue = "0") @Min(0) @Max(10_000) int page,
      @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
      @RequestParam(defaultValue = "lastOpenedAt,desc") String sort,
      @RequestParam(required = false) @Nullable ProjectStatus status) {
    String[] parts = sort.split(",", 2);
    String template = SORTS.get(parts[0]);
    String direction = parts.length > 1 ? parts[1].toLowerCase() : "desc";
    if (template == null || !(direction.equals("asc") || direction.equals("desc"))) {
      throw new ApiException(
          ErrorCode.VALIDATION_FAILED,
          "sort must be lastOpenedAt, name or createdAt, optionally ,asc or ,desc.");
    }
    long total = repository.count(status);
    List<ProjectSummary> items =
        repository.list(status, template.formatted(direction), size, page * size).stream()
            .map(repository::summary)
            .toList();
    return Page.of(items, page, size, total);
  }

  @GetMapping("/{projectId}")
  @Operation(operationId = "getProject", summary = "Project details and counters")
  ProjectWeb.Detail get(@PathVariable UUID projectId) {
    return detail(load(projectId), false);
  }

  @PatchMapping("/{projectId}")
  @Operation(operationId = "updateProject", summary = "Rename a project or set focus folders")
  ProjectWeb.Detail patch(
      @PathVariable UUID projectId, @Valid @RequestBody ProjectWeb.PatchInput input) {
    Row row = load(projectId);
    if (input.name() != null) {
      String name = input.name().strip();
      if (name.isEmpty()) {
        throw new ApiException(ErrorCode.VALIDATION_FAILED, "The name can't be blank.");
      }
      repository.rename(projectId, name);
    }
    boolean focusChanged = false;
    if (input.focusPaths() != null) {
      List<String> focus = new ArrayList<>();
      for (String raw : input.focusPaths()) {
        String path;
        try {
          path = PathRules.normalize(raw);
        } catch (UnsafePathException e) {
          throw new ApiException(ErrorCode.PATH_INVALID, "Invalid focus folder: " + e.getMessage());
        }
        if (!repository.file(projectId, path).map(f -> f.kind().equals("DIR")).orElse(false)) {
          throw new ApiException(
              ErrorCode.PATH_INVALID, "Focus folder not found: " + PathRules.abbreviate(path));
        }
        if (!focus.contains(path)) {
          focus.add(path);
        }
      }
      focusChanged = !focus.equals(row.focusPaths());
      repository.setFocusPaths(projectId, focus);
    }
    return detail(load(projectId), focusChanged);
  }

  @PostMapping("/{projectId}/opened")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  @Operation(operationId = "markProjectOpened", summary = "Record that the project was opened")
  void opened(@PathVariable UUID projectId) {
    load(projectId);
    repository.touchOpened(projectId);
  }

  @DeleteMapping("/{projectId}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  @Operation(
      operationId = "deleteProject",
      summary = "Delete a project and all its data (typed confirmation)")
  void delete(
      @PathVariable UUID projectId, @RequestParam(required = false) @Nullable String confirmName) {
    Row row = load(projectId);
    if (confirmName == null || !confirmName.equals(row.name())) {
      throw new ApiException(
          ErrorCode.CONFIRMATION_REQUIRED,
          "Type the project name to confirm deletion.",
          "Deleting removes the project's files, analysis and learning data.",
          Map.of("expectedName", row.name()));
    }
    projects.delete(projectId);
  }

  private Row load(UUID projectId) {
    return repository
        .find(projectId)
        .orElseThrow(() ->
            new ApiException(ErrorCode.PROJECT_NOT_FOUND, "This project doesn't exist anymore."));
  }

  private ProjectWeb.Detail detail(Row r, boolean analysisRecommended) {
    ProjectSummary s = repository.summary(r);
    return new ProjectWeb.Detail(
        s.id(),
        s.name(),
        s.sourceType(),
        s.status(),
        s.primaryLanguages(),
        s.sizeBytes(),
        s.diskUsageBytes(),
        s.createdAt(),
        s.lastOpenedAt(),
        s.learning(),
        s.activeJob(),
        new ProjectWeb.Source(
            r.sourceUrl(), r.sourceRef(), r.commitSha(), r.archiveSha256(), r.originalFilename()),
        new ProjectWeb.Counts(
            r.fileCount(),
            r.sourceFileCount(),
            r.ignoredFileCount(),
            r.sensitiveFileCount(),
            r.binaryFileCount(),
            r.diagnosticFileCount()),
        repository.languages(r.id()).stream()
            .map(l -> new ProjectWeb.Language(l.language(), l.fileCount(), l.loc()))
            .toList(),
        r.focusPaths(),
        r.analyzedAt(),
        r.indexedAt(),
        analysisRecommended);
  }
}
