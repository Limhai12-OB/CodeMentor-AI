package com.codementor.indexing.internal;

import com.codementor.analysis.CodeFacts;
import com.codementor.analysis.SymbolSummary;
import com.codementor.indexing.internal.IndexRepository.Version;
import com.codementor.indexing.internal.SearchWeb.AnalysisStarted;
import com.codementor.indexing.internal.SearchWeb.AnalysisState;
import com.codementor.indexing.internal.SearchWeb.AnalysisStatus;
import com.codementor.indexing.internal.SearchWeb.CodeCount;
import com.codementor.indexing.internal.SearchWeb.DiagnosticSummary;
import com.codementor.indexing.internal.SearchWeb.FileCounts;
import com.codementor.indexing.internal.SearchWeb.IndexStatus;
import com.codementor.indexing.internal.SearchWeb.RelatedReason;
import com.codementor.indexing.internal.SearchWeb.RelatedSymbol;
import com.codementor.indexing.internal.SearchWeb.SearchRequest;
import com.codementor.indexing.internal.SearchWeb.SearchResponse;
import com.codementor.indexing.internal.SearchWeb.TriggerAnalysisRequest;
import com.codementor.jobs.JobRef;
import com.codementor.jobs.JobType;
import com.codementor.jobs.JobView;
import com.codementor.jobs.Jobs;
import com.codementor.project.ProjectStatus;
import com.codementor.project.ProjectSummary;
import com.codementor.project.Projects;
import com.codementor.shared.ApiException;
import com.codementor.shared.ApiPaths;
import com.codementor.shared.ErrorCode;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Search, analysis trigger/status and related symbols (API_CONTRACTS.md §4, §6.1, §6.2). */
@RestController
@Validated
@Tag(name = "Search & analysis")
@RequestMapping(ApiPaths.V1 + "/projects/{projectId}")
class SearchController {

  private final SearchService search;
  private final IndexRepository index;
  private final Projects projects;
  private final Jobs jobs;
  private final CodeFacts facts;
  private final JdbcClient jdbc;
  private final com.codementor.analysis.OverviewFacts overviewFacts;

  SearchController(
      SearchService search,
      IndexRepository index,
      Projects projects,
      Jobs jobs,
      CodeFacts facts,
      JdbcClient jdbc,
      com.codementor.analysis.OverviewFacts overviewFacts) {
    this.search = search;
    this.index = index;
    this.projects = projects;
    this.jobs = jobs;
    this.facts = facts;
    this.jdbc = jdbc;
    this.overviewFacts = overviewFacts;
  }

  @PostMapping("/search")
  @Operation(summary = "Hybrid code search (keyword + semantic + symbol), with filters")
  SearchResponse search(@PathVariable UUID projectId, @Valid @RequestBody SearchRequest request) {
    return search.search(projectId, request);
  }

  @PostMapping("/analysis")
  @ResponseStatus(HttpStatus.ACCEPTED)
  @Operation(summary = "Re-run analysis and indexing, or only rebuild the search index")
  AnalysisStarted trigger(
      @PathVariable UUID projectId, @Valid @RequestBody TriggerAnalysisRequest request) {
    ProjectSummary project = requireProject(projectId);
    List<JobView> active = jobs.list(true, projectId);
    if (!active.isEmpty()) {
      throw new ApiException(
          ErrorCode.JOB_ALREADY_RUNNING,
          "This project already has a job running.",
          "Wait for it to finish or cancel it.",
          Map.of("job", active.getFirst()));
    }
    if (project.status() != ProjectStatus.READY && project.status() != ProjectStatus.PARTIAL) {
      throw new ApiException(
          ErrorCode.PROJECT_NOT_READY, "The project is " + project.status() + ".");
    }
    JobRef ref =
        request.scope().equals("INDEX_ONLY")
            ? jobs.submit(JobType.REINDEX, projectId, Map.of())
            : jobs.submit(JobType.REANALYZE, projectId, Map.of("mode", request.mode()));
    return new AnalysisStarted(ref);
  }

  @GetMapping("/overview")
  @Operation(summary = "Everything the Overview screen shows, in one call")
  SearchWeb.OverviewView overview(@PathVariable UUID projectId) {
    AnalysisStatus status = status(projectId); // 404 for unknown projects
    var routes = overviewFacts.routes(projectId);
    return new SearchWeb.OverviewView(
        overviewFacts.technologies(projectId),
        overviewFacts.structure(projectId),
        overviewFacts.modules(projectId),
        overviewFacts.entryPoints(projectId),
        routes.size(),
        routes.size() > 12 ? routes.subList(0, 12) : routes,
        overviewFacts.keyComponents(projectId, 5),
        status,
        overviewFacts.complexity(projectId, 5));
  }

  @GetMapping("/analysis/status")
  @Operation(summary = "Analysis, index and diagnostics status of a project")
  AnalysisStatus status(@PathVariable UUID projectId) {
    ProjectSummary project = requireProject(projectId);
    JobView activeJob = jobs.list(true, projectId).stream().findFirst().orElse(null);

    Map<String, Long> parse = new LinkedHashMap<>();
    jdbc.sql(
            "SELECT parse_status, count(*) FROM project_file WHERE project_id = :p AND kind = 'FILE' GROUP BY parse_status")
        .param("p", projectId)
        .query((rs, n) -> parse.put(rs.getString(1), rs.getLong(2)))
        .list();
    var row =
        jdbc.sql("SELECT analyzed_at, analysis_version FROM project WHERE id = :p")
            .param("p", projectId)
            .query((rs, n) -> new Object[] {rs.getTimestamp(1), rs.getString(2)})
            .single();
    Timestamp analyzedAt = (Timestamp) row[0];
    String analysisState =
        project.status() == ProjectStatus.ANALYZING
            ? "RUNNING"
            : project.status() == ProjectStatus.FAILED
                ? "FAILED"
                : analyzedAt != null
                    ? "DONE"
                    : project.status() == ProjectStatus.IMPORTING ? "NOT_STARTED" : "NOT_STARTED";
    AnalysisState analysis =
        new AnalysisState(
            analysisState,
            analyzedAt == null ? null : analyzedAt.toInstant(),
            (String) row[1],
            new FileCounts(
                parse.getOrDefault("PARSED", 0L),
                parse.getOrDefault("PARTIAL", 0L),
                parse.getOrDefault("FAILED", 0L),
                parse.getOrDefault("TIMEOUT", 0L),
                parse.getOrDefault("SKIPPED", 0L)));

    Version searchable = index.searchable(projectId).orElse(null);
    Version latest = index.latest(projectId).orElse(null);
    Version shown = searchable != null ? searchable : latest;
    String indexState =
        shown == null
            ? "NOT_STARTED"
            : switch (shown.status()) {
              case "BUILDING" -> "BUILDING";
              case "READY" -> "READY";
              case "STALE" -> "STALE";
              default -> "FAILED";
            };
    IndexRepository.Counts counts = index.fileCounts(projectId, shown == null ? null : shown.id());
    long chunks = shown == null ? 0 : shown.chunkCount();
    long embedded = shown == null ? 0 : shown.embeddedCount();
    IndexStatus indexStatus =
        new IndexStatus(
            indexState,
            shown == null ? null : shown.id(),
            shown == null ? null : shown.model(),
            shown == null ? null : shown.dim(),
            chunks,
            embedded,
            embedded > 0,
            chunks == 0 ? 0 : Math.round(1000.0 * embedded / chunks) / 1000.0,
            counts.indexedFiles(),
            counts.ignoredFiles(),
            counts.sensitiveFiles(),
            shown == null || !List.of("READY", "STALE").contains(shown.status())
                ? null
                : shown.completedAt());

    long[] severities = new long[2];
    List<CodeCount> byCode = new ArrayList<>();
    jdbc.sql(
            "SELECT severity, code, count(*) FROM processing_diagnostic WHERE project_id = :p GROUP BY severity, code ORDER BY count(*) DESC, code")
        .param("p", projectId)
        .query((rs, n) -> {
          if (rs.getString(1).equals("ERROR")) severities[0] += rs.getLong(3);
          else if (rs.getString(1).equals("WARNING")) severities[1] += rs.getLong(3);
          byCode.add(new CodeCount(rs.getString(2), rs.getLong(3)));
          return null;
        })
        .list();
    return new AnalysisStatus(
        project.status(),
        activeJob,
        analysis,
        indexStatus,
        new DiagnosticSummary(severities[0], severities[1], byCode));
  }

  @GetMapping("/symbols/{symbolId}/related")
  @Operation(summary = "Related symbols: structural neighbours first, then similar code")
  List<RelatedSymbol> related(
      @PathVariable UUID projectId,
      @PathVariable UUID symbolId,
      @RequestParam(defaultValue = "10") @Min(1) @Max(20) int limit) {
    requireProject(projectId);
    if (facts.summaries(projectId, List.of(symbolId)).isEmpty()) {
      throw new ApiException(ErrorCode.SYMBOL_NOT_FOUND, "Symbol not found.");
    }
    // Structural: direct EXACT/NAME_MATCH relations, by kind priority (RAG_SPECIFICATION §3.2).
    record Hit(UUID id, double score, RelatedReason reason) {}
    Map<UUID, Hit> hits = new LinkedHashMap<>();
    jdbc.sql(
            """
            SELECT other, kind, confidence FROM (
              SELECT r.to_symbol_id AS other, r.kind, r.confidence,
                     CASE r.kind WHEN 'CALLS' THEN 1 WHEN 'INJECTS' THEN 3 WHEN 'EXTENDS' THEN 4 WHEN 'IMPLEMENTS' THEN 4
                                 WHEN 'MAPS_ENTITY' THEN 5 WHEN 'REPOSITORY_FOR' THEN 5 ELSE 6 END AS prio
              FROM symbol_relation r WHERE r.project_id = :p AND r.from_symbol_id = :s AND r.to_symbol_id IS NOT NULL
                AND r.confidence IN ('EXACT', 'NAME_MATCH') AND r.kind <> 'ANNOTATED_WITH'
              UNION ALL
              SELECT r.from_symbol_id, r.kind, r.confidence,
                     CASE r.kind WHEN 'CALLS' THEN 2 WHEN 'INJECTS' THEN 3 WHEN 'EXTENDS' THEN 4 WHEN 'IMPLEMENTS' THEN 4 ELSE 6 END
              FROM symbol_relation r WHERE r.project_id = :p AND r.to_symbol_id = :s
                AND r.confidence IN ('EXACT', 'NAME_MATCH') AND r.kind <> 'ANNOTATED_WITH'
            ) x WHERE other <> :s ORDER BY prio, CASE confidence WHEN 'EXACT' THEN 0 ELSE 1 END, other
            """)
        .param("p", projectId)
        .param("s", symbolId)
        .query((rs, n) -> {
          UUID other = rs.getObject(1, UUID.class);
          if (!hits.containsKey(other) && hits.size() < limit) {
            double score =
                Math.round(
                        (1.0 - 0.02 * hits.size())
                            * (rs.getString(3).equals("EXACT") ? 1.0 : 0.9)
                            * 1000)
                    / 1000.0;
            hits.put(
                other,
                new Hit(
                    other,
                    score,
                    new RelatedReason("STRUCTURAL", rs.getString(2), rs.getString(3), null)));
          }
          return null;
        })
        .list();
    // Similar code: nearest symbol chunks to this symbol's first chunk (exact distance, same
    // version).
    Version version = index.searchable(projectId).orElse(null);
    if (hits.size() < limit
        && version != null
        && version.dim() != null
        && version.embeddedCount() > 0) {
      jdbc.sql(
              """
              WITH me AS (
                -- The symbol's own chunk, else the smallest chunk containing it (small types are one chunk).
                SELECT ce.embedding, c.id AS chunk_id FROM symbol t
                  JOIN chunk c ON c.index_version_id = :v AND c.file_id = t.file_id
                       AND c.start_line <= t.start_line AND c.end_line >= t.end_line
                  JOIN chunk_embedding ce ON ce.chunk_id = c.id
                WHERE t.id = :s
                ORDER BY (c.symbol_id = :s) DESC NULLS LAST, c.end_line - c.start_line, c.part LIMIT 1
              )
              SELECT c.symbol_id, max(1 - (ce.embedding <=> me.embedding)) AS similarity
              FROM me, chunk_embedding ce JOIN chunk c ON c.id = ce.chunk_id JOIN project_file f ON f.id = c.file_id
              WHERE ce.index_version_id = :v AND ce.dim = :dim AND c.symbol_id IS NOT NULL AND c.symbol_id <> :s AND c.id <> me.chunk_id AND NOT f.is_sensitive
              GROUP BY c.symbol_id ORDER BY similarity DESC, c.symbol_id LIMIT 40
              """)
          .param("v", version.id())
          .param("dim", version.dim())
          .param("s", symbolId)
          .query((rs, n) -> {
            UUID other = rs.getObject(1, UUID.class);
            double similarity = Math.round(rs.getDouble(2) * 1000) / 1000.0;
            if (!hits.containsKey(other) && hits.size() < limit) {
              hits.put(
                  other,
                  new Hit(
                      other,
                      Math.round(similarity * 0.7 * 1000) / 1000.0,
                      new RelatedReason("SIMILAR_CODE", null, null, similarity)));
            }
            return null;
          })
          .list();
    }
    Map<UUID, SymbolSummary> summaries = new LinkedHashMap<>();
    facts
        .summaries(projectId, new ArrayList<>(hits.keySet()))
        .forEach(s -> summaries.put(s.id(), s));
    return hits.values().stream()
        .filter(h -> summaries.containsKey(h.id()))
        .map(h -> new RelatedSymbol(summaries.get(h.id()), h.score(), h.reason()))
        .toList();
  }

  private ProjectSummary requireProject(UUID projectId) {
    return projects
        .summary(projectId)
        .orElseThrow(() -> new ApiException(ErrorCode.PROJECT_NOT_FOUND, "Project not found."));
  }
}
