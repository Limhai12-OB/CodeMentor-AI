package com.codementor.indexing.internal;

import com.codementor.analysis.SymbolSummary;
import com.codementor.jobs.JobRef;
import com.codementor.jobs.JobView;
import com.codementor.project.ProjectStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Request/response records of the search and analysis APIs (API_CONTRACTS.md §4, §6.1, §6.2). */
final class SearchWeb {

  private SearchWeb() {}

  @Schema(name = "SearchFilters")
  record SearchFilters(
      @Nullable @Size(max = 10) List<@Size(max = 40) String> languages,
      @Nullable @Size(max = 300) String pathPrefix,
      @Nullable @Size(max = 10) List<@Size(max = 40) String> roles,
      @Nullable @Size(max = 10) List<@Pattern(regexp = "[A-Z_]{2,30}") String> symbolKinds) {}

  @Schema(name = "SearchRequest")
  record SearchRequest(
      @NotBlank @Size(max = 500) String query,
      @Nullable @Pattern(regexp = "HYBRID|KEYWORD|SEMANTIC") String mode,
      @Nullable @Valid SearchFilters filters,
      @Nullable @Min(0) @Max(100) Integer page,
      @Nullable @Min(1) @Max(50) Integer size) {}

  @Schema(name = "SearchSymbolRef")
  record SymbolRef(UUID id, String name, String kind) {}

  /** 1-based line and columns; {@code endCol} is exclusive. */
  @Schema(name = "SearchHighlight")
  record Highlight(int line, int startCol, int endCol) {}

  @Schema(name = "SearchResult")
  record SearchResult(
      UUID chunkId,
      UUID fileId,
      String path,
      int startLine,
      int endLine,
      @Nullable SymbolRef symbol,
      String language,
      String snippet,
      List<Highlight> highlights,
      double score,
      @Schema(allowableValues = {"KEYWORD", "SEMANTIC", "BOTH", "SYMBOL"}) String matchType) {}

  @Schema(name = "SearchResponse")
  record SearchResponse(
      List<SearchResult> items,
      int page,
      int size,
      long totalItems,
      int totalPages,
      @Schema(allowableValues = {"HYBRID", "KEYWORD", "SEMANTIC", "KEYWORD_ONLY"})
          String effectiveMode,
      double semanticCoverage) {}

  @Schema(name = "TriggerAnalysisRequest")
  record TriggerAnalysisRequest(
      @NotNull @Pattern(regexp = "INCREMENTAL|FULL") String mode,
      @NotNull @Pattern(regexp = "ANALYSIS_AND_INDEX|INDEX_ONLY") String scope) {}

  @Schema(name = "AnalysisStarted")
  record AnalysisStarted(JobRef job) {}

  @Schema(name = "AnalysisFileCounts")
  record FileCounts(long parsed, long partial, long failed, long timeout, long skipped) {}

  @Schema(name = "AnalysisState")
  record AnalysisState(
      @Schema(allowableValues = {"NOT_STARTED", "RUNNING", "DONE", "FAILED"}) String state,
      @Nullable Instant analyzedAt,
      @Nullable String analyzerVersion,
      FileCounts files) {}

  @Schema(name = "IndexStatus")
  record IndexStatus(
      @Schema(allowableValues = {"NOT_STARTED", "BUILDING", "READY", "STALE", "FAILED"})
          String state,
      @Nullable UUID versionId,
      @Nullable String embeddingModel,
      @Nullable Integer embeddingDim,
      long chunksTotal,
      long chunksEmbedded,
      boolean semanticAvailable,
      double semanticCoverage,
      long indexedFiles,
      long ignoredFiles,
      long sensitiveFiles,
      @Nullable Instant lastIndexedAt) {}

  @Schema(name = "DiagnosticCodeCount")
  record CodeCount(String code, long count) {}

  @Schema(name = "DiagnosticSummary")
  record DiagnosticSummary(long errors, long warnings, List<CodeCount> byCode) {}

  @Schema(name = "AnalysisStatus")
  record AnalysisStatus(
      ProjectStatus projectStatus,
      @Nullable JobView activeJob,
      AnalysisState analysis,
      IndexStatus index,
      DiagnosticSummary diagnostics) {}

  /**
   * One call for the Overview screen (API_CONTRACTS.md §4). The project itself comes from {@code
   * GET /projects/{id}}; learning progress arrives with learning paths (Phase 5).
   */
  @Schema(name = "OverviewView")
  record OverviewView(
      List<com.codementor.analysis.OverviewFacts.TechnologyView> technologies,
      List<com.codementor.analysis.OverviewFacts.StructureEntry> structure,
      com.codementor.analysis.OverviewFacts.ModuleGraph modules,
      List<com.codementor.analysis.OverviewFacts.EntryPoint> entryPoints,
      int routesCount,
      List<com.codementor.analysis.OverviewFacts.Route> routes,
      List<com.codementor.analysis.OverviewFacts.SymbolMetric> keyComponents,
      AnalysisStatus status,
      com.codementor.analysis.OverviewFacts.Complexity complexity) {}

  @Schema(name = "RelatedReason")
  record RelatedReason(
      @Schema(allowableValues = {"STRUCTURAL", "SIMILAR_CODE"}) String kind,
      @Nullable String relation,
      @Nullable String confidence,
      @Nullable Double similarity) {}

  @Schema(name = "RelatedSymbol")
  record RelatedSymbol(SymbolSummary symbol, double score, RelatedReason reason) {}
}
