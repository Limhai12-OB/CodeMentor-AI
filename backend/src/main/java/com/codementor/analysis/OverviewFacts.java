package com.codementor.analysis;

import com.codementor.shared.Page;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * Project-level analysis facts for the Overview (API_CONTRACTS.md §4; FR-040…FR-047). Every value
 * comes from persisted analysis results; nothing is inferred by an AI model.
 */
public interface OverviewFacts {

  @Schema(name = "TechnologyEvidence")
  record Evidence(UUID fileId, String path, @Nullable Integer line, @Nullable String detail) {}

  @Schema(name = "TechnologyView")
  record TechnologyView(
      String name,
      @Schema(
              allowableValues = {
                "LANGUAGE",
                "FRAMEWORK",
                "BUILD",
                "DATA",
                "TESTING",
                "TOOLING",
                "RUNTIME"
              })
          String category,
      @Nullable String version,
      @Schema(allowableValues = {"HIGH", "MEDIUM"}) String confidence,
      List<Evidence> evidence) {}

  /** A top-level directory (below a single wrapper folder, single-child chains collapsed). */
  @Schema(name = "StructureEntry")
  record StructureEntry(
      String path,
      boolean directory,
      @Nullable String role,
      int files,
      long loc,
      List<String> languages,
      int ignoredFiles,
      int sensitiveFiles) {}

  @Schema(name = "ModuleNodeView")
  record ModuleNode(
      UUID id,
      String key,
      String label,
      String layer,
      int fileCount,
      int loc,
      int fanIn,
      int fanOut,
      double centrality) {}

  @Schema(name = "ModuleEdgeView")
  record ModuleEdge(UUID from, UUID to, int weight) {}

  @Schema(name = "ModuleGraphView")
  record ModuleGraph(List<ModuleNode> nodes, List<ModuleEdge> edges) {}

  @Schema(name = "ModuleFile")
  record ModuleFile(
      UUID fileId,
      String path,
      @Nullable String language,
      @Nullable String role,
      @Nullable Integer loc) {}

  @Schema(name = "EntryPointView")
  record EntryPoint(
      String kind,
      UUID fileId,
      String path,
      @Nullable SymbolSummary symbol,
      Map<String, Object> detail) {}

  @Schema(name = "ProjectRoute")
  record Route(
      String framework,
      @Nullable String httpMethod,
      String path,
      @Nullable SymbolSummary handler,
      UUID fileId,
      String filePath,
      @Nullable Integer line) {}

  @Schema(name = "ExternalDependencyView")
  record Dependency(
      String ecosystem,
      String name,
      @Nullable String version,
      @Nullable String scope,
      UUID manifestFileId,
      String manifestPath,
      @Nullable Integer line) {}

  /** A symbol with a metric (lines, complexity or the number of files using it). */
  @Schema(name = "SymbolMetric")
  record SymbolMetric(SymbolSummary symbol, int value) {}

  @Schema(name = "FileMetric")
  record FileMetric(UUID fileId, String path, int loc) {}

  /** "Indicators, not quality scores" (SCREEN_SPECIFICATION S3). */
  @Schema(name = "ComplexityView")
  record Complexity(
      List<FileMetric> largestFiles,
      List<SymbolMetric> longestMethods,
      List<SymbolMetric> mostComplexMethods,
      List<SymbolMetric> highestFanIn) {}

  @Schema(name = "ProcessingDiagnostic")
  record Diagnostic(
      UUID id,
      String stage,
      String severity,
      String code,
      String message,
      @Nullable UUID fileId,
      @Nullable String path,
      @Nullable Integer line,
      Instant createdAt) {}

  List<TechnologyView> technologies(UUID projectId);

  List<StructureEntry> structure(UUID projectId);

  ModuleGraph modules(UUID projectId);

  /** Files of a module; empty if the module is not part of the project. */
  List<ModuleFile> moduleFiles(UUID projectId, UUID moduleId);

  List<EntryPoint> entryPoints(UUID projectId);

  List<Route> routes(UUID projectId);

  List<Dependency> dependencies(UUID projectId);

  Complexity complexity(UUID projectId, int limit);

  /**
   * Top-level types, React components and functions used by the most other files (EXACT/NAME_MATCH
   * relations), for "Key components".
   */
  List<SymbolMetric> keyComponents(UUID projectId, int limit);

  Page<Diagnostic> diagnostics(
      UUID projectId, @Nullable String stage, @Nullable String severity, int page, int size);
}
