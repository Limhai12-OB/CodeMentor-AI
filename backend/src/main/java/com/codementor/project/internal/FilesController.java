package com.codementor.project.internal;

import com.codementor.project.internal.ProjectRepository.FileRow;
import com.codementor.security.MaskedRange;
import com.codementor.security.SecretScanner;
import com.codementor.shared.ApiException;
import com.codementor.shared.ApiPaths;
import com.codementor.shared.ErrorCode;
import com.codementor.workspace.PathGuard;
import com.codementor.workspace.PathRules;
import com.codementor.workspace.ResolvedPath;
import com.codementor.workspace.TextFiles;
import com.codementor.workspace.UnsafePathException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** Files API (API_CONTRACTS.md §5; FR-015, NFR-021). Pre-analysis subset of metadata. */
@RestController
@Validated
@Tag(name = "Files")
@RequestMapping(ApiPaths.V1 + "/projects/{projectId}/files")
class FilesController {

  static final long MAX_CONTENT_BYTES = 1024 * 1024;
  private static final int MAX_CHILDREN = 5_000;
  private static final int MAX_INDEX = 50_000;
  private static final TypeReference<List<MaskedRange>> RANGES = new TypeReference<>() {};

  private final ProjectRepository repository;
  private final PathGuard guard;
  private final JsonMapper json;

  FilesController(ProjectRepository repository, PathGuard guard, JsonMapper json) {
    this.repository = repository;
    this.guard = guard;
    this.json = json;
  }

  @GetMapping("/tree")
  @Operation(
      operationId = "getFileTree",
      summary = "Children of a folder ('' = root), folders first")
  List<ProjectWeb.TreeNode> tree(
      @PathVariable UUID projectId,
      @RequestParam(defaultValue = "") String path,
      @RequestParam(defaultValue = "1") @Min(1) @Max(3) int depth,
      @RequestParam(defaultValue = "0") @Min(0) int offset) {
    requireProject(projectId);
    String parent = path.isEmpty() ? "" : normalize(path);
    if (!parent.isEmpty()) {
      FileRow dir = repository.file(projectId, parent).orElseThrow(FilesController::notFound);
      if (!dir.kind().equals("DIR")) {
        throw new ApiException(ErrorCode.PATH_INVALID, "Not a folder.");
      }
    }
    return children(projectId, parent, depth, offset);
  }

  @GetMapping("/content")
  @Operation(
      operationId = "getFileContent",
      summary = "File text (sensitive → no content; secrets masked)")
  ResponseEntity<ProjectWeb.Content> content(
      @PathVariable UUID projectId,
      @RequestParam String path,
      @RequestHeader(value = "If-None-Match", required = false) @Nullable String ifNoneMatch) {
    requireProject(projectId);
    String normalized = normalize(path);
    FileRow f = repository.file(projectId, normalized).orElseThrow(FilesController::notFound);
    if (!f.kind().equals("FILE")) {
      throw new ApiException(ErrorCode.PATH_INVALID, "Not a file.");
    }
    String etag = "\"" + (f.sha256() == null ? f.id().toString() : f.sha256()) + "\"";
    if (etag.equals(ifNoneMatch)) {
      return ResponseEntity.status(HttpStatus.NOT_MODIFIED).eTag(etag).build();
    }
    List<MaskedRange> ranges = json.readValue(f.maskedRangesJson(), RANGES);
    boolean sensitive = f.sensitiveReason() != null;
    boolean tooLarge = f.sizeBytes() > MAX_CONTENT_BYTES;
    String content = null;
    if (!sensitive && !f.binary() && !tooLarge) {
      ResolvedPath resolved = resolve(projectId, normalized);
      try {
        byte[] bytes = Files.readAllBytes(resolved.path());
        content = SecretScanner.applyMasks(TextFiles.decode(bytes, f.encoding()), ranges);
      } catch (IOException e) {
        throw new ApiException(ErrorCode.FILE_NOT_FOUND, "The file can't be read.");
      }
    }
    ProjectWeb.Content body =
        new ProjectWeb.Content(
            f.id(),
            f.path(),
            f.language(),
            f.lineCount() == null ? 0 : f.lineCount(),
            f.sizeBytes(),
            f.sha256(),
            sensitive,
            f.sensitiveReason(),
            f.binary(),
            tooLarge,
            content,
            ranges.stream()
                .map(r -> new ProjectWeb.Masked(r.line(), r.startCol(), r.endCol(), r.rule()))
                .toList());
    return ResponseEntity.ok().eTag(etag).cacheControl(CacheControl.noCache()).body(body);
  }

  @GetMapping("/metadata")
  @Operation(
      operationId = "getFileMetadata",
      summary = "File facts (analysis fields arrive in Phase 4)")
  ProjectWeb.Metadata metadata(@PathVariable UUID projectId, @RequestParam String path) {
    requireProject(projectId);
    FileRow f = repository.file(projectId, normalize(path)).orElseThrow(FilesController::notFound);
    return new ProjectWeb.Metadata(
        f.id(),
        f.path(),
        f.kind(),
        f.language(),
        f.role(),
        f.sizeBytes(),
        f.lineCount(),
        f.loc(),
        f.sha256(),
        f.encoding(),
        f.ignoreReason(),
        f.sensitiveReason(),
        f.binary(),
        f.parseStatus(),
        repository.fileDiagnostics(f.id()));
  }

  @GetMapping("/index")
  @Operation(
      operationId = "getFileIndex",
      summary = "All file paths (for quick open), up to 50,000")
  ProjectWeb.Index index(@PathVariable UUID projectId) {
    requireProject(projectId);
    List<String> paths = repository.paths(projectId, MAX_INDEX + 1);
    boolean truncated = paths.size() > MAX_INDEX;
    return new ProjectWeb.Index(truncated ? paths.subList(0, MAX_INDEX) : paths, truncated);
  }

  private List<ProjectWeb.TreeNode> children(UUID projectId, String parent, int depth, int offset) {
    List<FileRow> rows = repository.children(projectId, parent, MAX_CHILDREN + 1, offset);
    List<ProjectWeb.TreeNode> nodes = new ArrayList<>();
    for (int i = 0; i < Math.min(rows.size(), MAX_CHILDREN); i++) {
      FileRow r = rows.get(i);
      List<ProjectWeb.TreeNode> kids =
          depth > 1 && r.kind().equals("DIR") ? children(projectId, r.path(), depth - 1, 0) : null;
      boolean truncated = i == MAX_CHILDREN - 1 && rows.size() > MAX_CHILDREN;
      nodes.add(
          new ProjectWeb.TreeNode(
              r.id(),
              r.name(),
              r.path(),
              r.kind(),
              r.childCount(),
              r.language(),
              r.role(),
              r.sizeBytes(),
              new ProjectWeb.Flags(
                  r.ignoreReason(),
                  r.sensitiveReason(),
                  r.binary(),
                  r.parseStatus(),
                  r.hasDiagnostics()),
              kids,
              truncated));
    }
    return nodes;
  }

  private ResolvedPath resolve(UUID projectId, String path) {
    try {
      return guard.resolve(projectId, path);
    } catch (PathGuard.Denied e) {
      throw e.reason().equals("NOT_FOUND") || e.reason().equals("NOT_INVENTORIED")
          ? notFound()
          : new ApiException(ErrorCode.PATH_INVALID, e.getMessage());
    }
  }

  private void requireProject(UUID projectId) {
    if (!repository.exists(projectId)) {
      throw new ApiException(ErrorCode.PROJECT_NOT_FOUND, "This project doesn't exist anymore.");
    }
  }

  private static String normalize(String path) {
    try {
      return PathRules.normalize(path);
    } catch (UnsafePathException e) {
      throw new ApiException(ErrorCode.PATH_INVALID, e.getMessage());
    }
  }

  private static ApiException notFound() {
    return new ApiException(ErrorCode.FILE_NOT_FOUND, "File not found in this project.");
  }
}
