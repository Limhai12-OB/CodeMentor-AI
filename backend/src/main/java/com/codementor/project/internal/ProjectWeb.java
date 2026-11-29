package com.codementor.project.internal;

import com.codementor.project.ProjectSummary;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Response/request bodies of the projects and files APIs (API_CONTRACTS.md §3, §5). */
final class ProjectWeb {

  private ProjectWeb() {}

  @Schema(name = "ProjectSource")
  record Source(
      @Nullable String url,
      @Nullable String ref,
      @Nullable String commitSha,
      @Nullable String archiveSha256,
      @Nullable String originalFilename) {}

  @Schema(name = "ProjectCounts")
  record Counts(
      int files, int sourceFiles, int ignored, int sensitive, int binary, int withDiagnostics) {}

  @Schema(name = "ProjectLanguage")
  record Language(String language, int files, int loc) {}

  /**
   * ProjectSummary fields plus details (the contract's {@code ProjectDetail extends
   * ProjectSummary}).
   */
  @Schema(name = "ProjectDetail")
  record Detail(
      UUID id,
      String name,
      com.codementor.project.SourceType sourceType,
      com.codementor.project.ProjectStatus status,
      List<String> primaryLanguages,
      long sizeBytes,
      long diskUsageBytes,
      Instant createdAt,
      @Nullable Instant lastOpenedAt,
      ProjectSummary.@Nullable Learning learning,
      com.codementor.project.@Nullable ActiveJob activeJob,
      Source source,
      Counts counts,
      List<Language> languages,
      List<String> focusPaths,
      @Nullable Instant analyzedAt,
      @Nullable Instant indexedAt,
      boolean analysisRecommended) {}

  @Schema(name = "ProjectPatchInput")
  record PatchInput(
      @Nullable @Size(min = 1, max = 120) String name,
      @Nullable @Size(max = 50) List<String> focusPaths) {}

  @Schema(name = "TreeNodeFlags")
  record Flags(
      @Nullable String ignored,
      @Nullable String sensitive,
      boolean binary,
      String parseStatus,
      boolean hasDiagnostics) {}

  @Schema(name = "TreeNode")
  record TreeNode(
      UUID id,
      String name,
      String path,
      String kind,
      @Nullable Integer childCount,
      @Nullable String language,
      @Nullable String role,
      long sizeBytes,
      Flags flags,
      @Nullable List<TreeNode> children,
      boolean truncated) {}

  @Schema(name = "MaskedRangeView")
  record Masked(int line, int startCol, int endCol, String rule) {}

  @Schema(name = "FileContent")
  record Content(
      UUID fileId,
      String path,
      @Nullable String language,
      int lineCount,
      long sizeBytes,
      @Nullable String sha256,
      boolean sensitive,
      @Nullable String sensitiveReason,
      boolean binary,
      boolean tooLarge,
      @Nullable String content,
      List<Masked> maskedRanges) {}

  @Schema(name = "FileDiagnostic")
  record Diagnostic(String severity, String code, String message, @Nullable Integer line) {}

  @Schema(name = "FileMetadata")
  record Metadata(
      UUID fileId,
      String path,
      String kind,
      @Nullable String language,
      @Nullable String role,
      long sizeBytes,
      @Nullable Integer lineCount,
      @Nullable Integer loc,
      @Nullable String sha256,
      @Nullable String encoding,
      @Nullable String ignored,
      @Nullable String sensitive,
      boolean binary,
      String parseStatus,
      List<Diagnostic> diagnostics) {}

  @Schema(name = "FileIndex")
  record Index(List<String> paths, boolean truncated) {}
}
