package com.codementor.analysis.internal;

import com.codementor.analysis.OverviewFacts;
import com.codementor.analysis.OverviewFacts.Complexity;
import com.codementor.analysis.OverviewFacts.Dependency;
import com.codementor.analysis.OverviewFacts.Diagnostic;
import com.codementor.analysis.OverviewFacts.EntryPoint;
import com.codementor.analysis.OverviewFacts.ModuleFile;
import com.codementor.analysis.OverviewFacts.ModuleGraph;
import com.codementor.analysis.OverviewFacts.Route;
import com.codementor.analysis.OverviewFacts.StructureEntry;
import com.codementor.analysis.OverviewFacts.TechnologyView;
import com.codementor.project.Projects;
import com.codementor.shared.ApiException;
import com.codementor.shared.ApiPaths;
import com.codementor.shared.ErrorCode;
import com.codementor.shared.Page;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Project facts for the Overview, one endpoint per panel (API_CONTRACTS.md §4; P4-24). */
@RestController
@Validated
@Tag(name = "Project overview")
@RequestMapping(ApiPaths.V1 + "/projects/{projectId}")
class OverviewFactsController {

  private final OverviewFacts facts;
  private final Projects projects;

  OverviewFactsController(OverviewFacts facts, Projects projects) {
    this.facts = facts;
    this.projects = projects;
  }

  @GetMapping("/technologies")
  @Operation(summary = "Detected technologies with evidence lines")
  List<TechnologyView> technologies(@PathVariable UUID projectId) {
    return facts.technologies(require(projectId));
  }

  @GetMapping("/structure")
  @Operation(summary = "Top-level directories with role, counts and languages")
  List<StructureEntry> structure(@PathVariable UUID projectId) {
    return facts.structure(require(projectId));
  }

  @GetMapping("/modules")
  @Operation(summary = "Module graph (nodes with layer and centrality, weighted edges)")
  ModuleGraph modules(@PathVariable UUID projectId) {
    return facts.modules(require(projectId));
  }

  @GetMapping("/modules/{moduleId}/files")
  @Operation(summary = "Files of one module")
  List<ModuleFile> moduleFiles(@PathVariable UUID projectId, @PathVariable UUID moduleId) {
    List<ModuleFile> files = facts.moduleFiles(require(projectId), moduleId);
    if (files.isEmpty()
        && facts.modules(projectId).nodes().stream().noneMatch(n -> n.id().equals(moduleId))) {
      throw new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "Module not found.");
    }
    return files;
  }

  @GetMapping("/entry-points")
  @Operation(summary = "Entry points (main methods, Spring Boot applications, …)")
  List<EntryPoint> entryPoints(@PathVariable UUID projectId) {
    return facts.entryPoints(require(projectId));
  }

  @GetMapping("/routes")
  @Operation(summary = "HTTP routes with their handlers")
  List<Route> routes(@PathVariable UUID projectId) {
    return facts.routes(require(projectId));
  }

  @GetMapping("/dependencies")
  @Operation(summary = "External dependencies declared in build manifests")
  List<Dependency> dependencies(@PathVariable UUID projectId) {
    return facts.dependencies(require(projectId));
  }

  @GetMapping("/complexity")
  @Operation(summary = "Size and complexity indicators (not quality scores)")
  Complexity complexity(
      @PathVariable UUID projectId, @RequestParam(defaultValue = "5") @Min(1) @Max(20) int limit) {
    return facts.complexity(require(projectId), limit);
  }

  @GetMapping("/diagnostics")
  @Operation(summary = "Processing diagnostics (parse errors, skipped files, …)")
  Page<Diagnostic> diagnostics(
      @PathVariable UUID projectId,
      @RequestParam(required = false)
          @Nullable
          @Pattern(regexp = "EXTRACTING|SCANNING|ANALYZING|INDEXING")
          String stage,
      @RequestParam(required = false) @Nullable @Pattern(regexp = "INFO|WARNING|ERROR")
          String severity,
      @RequestParam(defaultValue = "0") @Min(0) @Max(10_000) int page,
      @RequestParam(defaultValue = "50") @Min(1) @Max(200) int size) {
    return facts.diagnostics(require(projectId), stage, severity, page, size);
  }

  private UUID require(UUID projectId) {
    if (!projects.exists(projectId))
      throw new ApiException(ErrorCode.PROJECT_NOT_FOUND, "Project not found.");
    return projectId;
  }
}
