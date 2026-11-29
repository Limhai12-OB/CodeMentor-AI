package com.codementor.indexing.internal;

import com.codementor.ai.AiGateway;
import com.codementor.ai.EmbeddingModelInfo;
import com.codementor.indexing.IdentifierSplitter;
import com.codementor.indexing.internal.IndexRepository.Version;
import com.codementor.indexing.internal.SearchWeb.Highlight;
import com.codementor.indexing.internal.SearchWeb.SearchFilters;
import com.codementor.indexing.internal.SearchWeb.SearchRequest;
import com.codementor.indexing.internal.SearchWeb.SearchResponse;
import com.codementor.indexing.internal.SearchWeb.SearchResult;
import com.codementor.indexing.internal.SearchWeb.SymbolRef;
import com.codementor.project.Projects;
import com.codementor.shared.ApiException;
import com.codementor.shared.ErrorCode;
import java.sql.Array;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Hybrid retrieval (INDEXING_STRATEGY.md §3–5, RAG_SPECIFICATION.md §4–6): keyword (FTS over
 * identifier-split fields, plus stemmed prose for docs), semantic (pgvector, exact for small
 * indexes, HNSW iterative scan for large ones) and exact symbol hits, fused with reciprocal rank
 * fusion in one SQL round trip. Mandatory filters: project, the searchable index version, and never
 * a sensitive file. Without a query vector the response reports {@code KEYWORD_ONLY}.
 */
@Service
class SearchService {

  private static final Logger log = LoggerFactory.getLogger(SearchService.class);
  static final int CANDIDATES = 40;
  static final int MAX_RESULTS = 100;
  static final int SNIPPET_LINES = 20;
  static final double W_KEYWORD = 1.0;
  static final double W_SEMANTIC = 1.0;
  static final double W_SYMBOL = 1.5;
  static final int RRF_K = 60;
  private static final Set<String> STOP_WORDS =
      Set.of(
          "a", "an", "and", "are", "as", "at", "be", "by", "do", "does", "for", "from", "how", "in",
          "is", "it", "of", "on", "or", "the", "this", "that", "to", "was", "what", "when", "where",
          "which", "who", "why", "with");

  private final IndexRepository repository;
  private final NamedParameterJdbcTemplate named;
  private final TransactionTemplate tx;
  private final AiGateway ai;
  private final Projects projects;
  private final IndexingProperties properties;

  SearchService(
      IndexRepository repository,
      NamedParameterJdbcTemplate named,
      TransactionTemplate tx,
      AiGateway ai,
      Projects projects,
      IndexingProperties properties) {
    this.repository = repository;
    this.named = named;
    this.tx = tx;
    this.ai = ai;
    this.projects = projects;
    this.properties = properties;
  }

  SearchResponse search(UUID projectId, SearchRequest request) {
    if (!projects.exists(projectId))
      throw new ApiException(ErrorCode.PROJECT_NOT_FOUND, "Project not found.");
    Version version =
        repository
            .searchable(projectId)
            .orElseThrow(() ->
                new ApiException(
                    ErrorCode.PROJECT_NOT_READY,
                    "This project has no search index yet.",
                    "Wait for the import to finish, or re-run analysis from the Overview."));
    String mode = request.mode() == null ? "HYBRID" : request.mode();
    int page = request.page() == null ? 0 : request.page();
    int size = request.size() == null ? 20 : request.size();

    List<String> terms = terms(request.query());
    Set<String> identifiers = IdentifierSplitter.identifiers(request.query());
    float @Nullable [] queryVector =
        mode.equals("KEYWORD") ? null : queryVector(version, request.query());
    String effective =
        mode.equals("KEYWORD")
            ? "KEYWORD"
            : queryVector == null
                ? "KEYWORD_ONLY"
                : mode.equals("SEMANTIC") ? "SEMANTIC" : "HYBRID";
    boolean useKeyword = !effective.equals("SEMANTIC");
    boolean useVector = queryVector != null;
    boolean useSymbols = useKeyword && !identifiers.isEmpty();

    List<Row> rows =
        useKeyword && terms.isEmpty() && !useVector && !useSymbols
            ? List.of()
            : run(
                projectId,
                version,
                request.filters(),
                terms,
                identifiers,
                queryVector,
                useKeyword && !terms.isEmpty(),
                useVector,
                useSymbols);
    List<SearchResult> results = new ArrayList<>();
    int from = Math.min(rows.size(), page * size);
    int to = Math.min(rows.size(), from + size);
    for (Row r : rows.subList(from, to)) results.add(toResult(r, terms));
    double coverage =
        version.chunkCount() == 0 ? 0 : (double) version.embeddedCount() / version.chunkCount();
    var p = com.codementor.shared.Page.of(results, page, size, rows.size());
    return new SearchResponse(
        p.items(),
        p.page(),
        p.size(),
        p.totalItems(),
        p.totalPages(),
        effective,
        Math.round(coverage * 1000) / 1000.0);
  }

  /** Query words for FTS: identifier-split, stop words dropped (unless nothing else is left). */
  static List<String> terms(String query) {
    List<String> all = new ArrayList<>();
    for (String w : IdentifierSplitter.split(query).split(" ")) {
      if (!w.isBlank() && w.matches("[a-z0-9_]+")) all.add(w);
    }
    List<String> content = all.stream().filter(w -> !STOP_WORDS.contains(w)).toList();
    List<String> chosen = new ArrayList<>(content.isEmpty() ? all : content);
    // Adjacent words joined, so "pets of" also matches the identifier petsOf (stored as "petsof").
    List<String> words = new ArrayList<>();
    for (String w : query.toLowerCase(Locale.ROOT).split("[^a-z0-9]+"))
      if (!w.isEmpty()) words.add(w);
    for (int n = 2; n <= 3; n++) {
      for (int i = 0; i + n <= words.size(); i++)
        chosen.add(String.join("", words.subList(i, i + n)));
    }
    return chosen.stream().distinct().limit(32).toList();
  }

  /**
   * The query embedded with the version's own model. Null (→ KEYWORD_ONLY) if the version has no
   * vectors, its model is not the one currently routed, or Ollama can't embed right now.
   */
  private float @Nullable [] queryVector(Version version, String query) {
    if (version.model() == null || version.dim() == null || version.embeddedCount() == 0)
      return null;
    try {
      EmbeddingModelInfo current = ai.embeddingModel();
      if (!current.model().equals(version.model()) || current.dimension() != version.dim())
        return null;
      List<float[]> v = ai.embed(List.of(query));
      return v.size() == 1 && v.get(0).length == version.dim() ? v.get(0) : null;
    } catch (ApiException e) {
      log.debug("Semantic search unavailable: {}", e.code());
      return null;
    }
  }

  record Row(
      UUID chunkId,
      UUID fileId,
      String path,
      @Nullable UUID symbolId,
      @Nullable String symbolName,
      @Nullable String symbolKind,
      String language,
      String kind,
      int startLine,
      int endLine,
      String content,
      double score,
      List<String> sources) {}

  private List<Row> run(
      UUID projectId,
      Version version,
      @Nullable SearchFilters filters,
      List<String> terms,
      Set<String> identifiers,
      float @Nullable [] queryVector,
      boolean useKeyword,
      boolean useVector,
      boolean useSymbols) {
    MapSqlParameterSource params =
        new MapSqlParameterSource().addValue("p", projectId).addValue("v", version.id());
    String filterSql = filterSql(filters, params);
    boolean hnsw = useVector && version.embeddedCount() > properties.exactSearchMaxChunks();
    List<String> ctes = new ArrayList<>();
    List<String> unions = new ArrayList<>();
    if (useKeyword) {
      params.addValue("tq", String.join(" | ", terms));
      ctes.add(
          """
          kw AS (
            SELECT c.id AS chunk_id,
                   row_number() OVER (ORDER BY ts_rank_cd('{0.05, 0.2, 0.4, 1.0}', c.tsv, to_tsquery('simple', :tq), 32)
                       + coalesce(ts_rank_cd(c.tsv_en, to_tsquery('english', :tq), 32), 0) * 0.8 DESC, c.id) AS r
            FROM chunk c JOIN project_file f ON f.id = c.file_id LEFT JOIN symbol s ON s.id = c.symbol_id
            WHERE c.project_id = :p AND c.index_version_id = :v AND NOT f.is_sensitive
              AND (c.tsv @@ to_tsquery('simple', :tq) OR c.tsv_en @@ to_tsquery('english', :tq))\
          """
              + filterSql
              + """

                ORDER BY r LIMIT %d
              )\
              """
                  .formatted(CANDIDATES));
      unions.add(
          "SELECT chunk_id, %s / (%d + r) AS score, 'KEYWORD' AS src FROM kw"
              .formatted(W_KEYWORD, RRF_K));
    }
    if (useVector) {
      int dim = version.dim(); // validated integer from the probe, never user input
      params
          .addValue("qv", Vectors.literal(queryVector))
          .addValue("dim", dim)
          .addValue("minsim", properties.semanticMinSimilarity());
      String distance =
          hnsw
              ? "(ce.embedding::vector(" + dim + ")) <=> CAST(:qv AS vector(" + dim + "))"
              : "ce.embedding <=> CAST(:qv AS vector)"; // uncast: exact distances via ix_ce_version
      ctes.add(
          """
          vec AS (
            SELECT ce.chunk_id, row_number() OVER (ORDER BY %s, ce.chunk_id) AS r, 1 - (%s) AS similarity
            FROM chunk_embedding ce JOIN chunk c ON c.id = ce.chunk_id JOIN project_file f ON f.id = c.file_id
                 LEFT JOIN symbol s ON s.id = c.symbol_id
            WHERE ce.index_version_id = :v AND ce.dim = %d AND c.project_id = :p AND NOT f.is_sensitive
              AND 1 - (%s) >= :minsim\
          """
                  .formatted(distance, distance, dim, distance)
              + filterSql
              + """

                ORDER BY %s LIMIT %d
              )\
              """
                  .formatted(distance, CANDIDATES));
      unions.add(
          "SELECT chunk_id, %s / (%d + r) AS score, 'SEMANTIC' AS src FROM vec"
              .formatted(W_SEMANTIC, RRF_K));
    }
    if (useSymbols) {
      params.addValue("ids", identifiers.toArray(String[]::new));
      ctes.add(
          """
          sym AS (
            SELECT c.id AS chunk_id, row_number() OVER (ORDER BY length(s.qualified_name), c.part, c.id) AS r
            FROM symbol s JOIN chunk c ON c.symbol_id = s.id AND c.index_version_id = :v JOIN project_file f ON f.id = c.file_id
            WHERE s.project_id = :p AND lower(s.name) = ANY(:ids) AND NOT f.is_sensitive\
          """
              + filterSql
              + """

                LIMIT 10
              )\
              """);
      unions.add(
          "SELECT chunk_id, %s / (%d + r) AS score, 'SYMBOL' AS src FROM sym"
              .formatted(W_SYMBOL, RRF_K));
    }
    if (ctes.isEmpty()) return List.of();
    String sql =
        "WITH "
            + String.join(",\n", ctes)
            + """
            ,
            fused AS (
              SELECT chunk_id, SUM(score) AS score, array_agg(DISTINCT src) AS sources FROM (
            """
            + String.join("\n    UNION ALL ", unions)
            + """
              ) u GROUP BY chunk_id
            )
            SELECT c.id, c.file_id, f.path, c.symbol_id, s.name AS symbol_name, s.kind AS symbol_kind, c.language, c.kind,
                   c.start_line, c.end_line, c.content, fu.score, fu.sources
            FROM fused fu JOIN chunk c ON c.id = fu.chunk_id JOIN project_file f ON f.id = c.file_id
                 LEFT JOIN symbol s ON s.id = c.symbol_id
            WHERE NOT f.is_sensitive
            """
            + (useVector
                ? "ORDER BY fu.score DESC, (SELECT similarity FROM vec WHERE vec.chunk_id = c.id) DESC NULLS LAST, f.path, c.start_line"
                : "ORDER BY fu.score DESC, f.path, c.start_line")
            + " LIMIT "
            + MAX_RESULTS;
    if (hnsw) {
      return tx.execute(status -> {
        named.getJdbcTemplate().execute("SET LOCAL hnsw.iterative_scan = relaxed_order");
        named.getJdbcTemplate().execute("SET LOCAL hnsw.ef_search = 80");
        named.getJdbcTemplate().execute("SET LOCAL hnsw.max_scan_tuples = 40000");
        return query(sql, params);
      });
    }
    return query(sql, params);
  }

  private List<Row> query(String sql, MapSqlParameterSource params) {
    return named.query(
        sql,
        params,
        (rs, n) ->
            new Row(
                rs.getObject("id", UUID.class),
                rs.getObject("file_id", UUID.class),
                rs.getString("path"),
                rs.getObject("symbol_id", UUID.class),
                rs.getString("symbol_name"),
                rs.getString("symbol_kind"),
                rs.getString("language"),
                rs.getString("kind"),
                rs.getInt("start_line"),
                rs.getInt("end_line"),
                rs.getString("content"),
                rs.getDouble("score"),
                strings(rs.getArray("sources"))));
  }

  /** User filters (FR-036), applied inside each candidate query. */
  private static String filterSql(@Nullable SearchFilters filters, MapSqlParameterSource params) {
    if (filters == null) return "";
    StringBuilder sql = new StringBuilder();
    if (filters.languages() != null && !filters.languages().isEmpty()) {
      sql.append(" AND c.language = ANY(:langs)");
      params.addValue(
          "langs",
          filters.languages().stream().map(l -> l.toLowerCase(Locale.ROOT)).toArray(String[]::new));
    }
    if (filters.pathPrefix() != null && !filters.pathPrefix().isBlank()) {
      sql.append(" AND f.path LIKE :prefix ESCAPE '\\'");
      params.addValue(
          "prefix",
          filters.pathPrefix().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%");
    }
    if (filters.roles() != null && !filters.roles().isEmpty()) {
      // File roles (SOURCE, TEST, CONFIG, …) or symbol roles (SPRING_SERVICE, …).
      sql.append(" AND (f.role = ANY(:roles) OR c.roles && CAST(:roles AS text[]))");
      params.addValue("roles", filters.roles().toArray(String[]::new));
    }
    if (filters.symbolKinds() != null && !filters.symbolKinds().isEmpty()) {
      sql.append(" AND s.kind = ANY(:kinds)");
      params.addValue("kinds", filters.symbolKinds().toArray(String[]::new));
    }
    return sql.toString();
  }

  // ------------------------------------------------------------------ snippet + highlights

  /** Up to 20 lines centred on the line matching the most query terms, with term offsets. */
  static SearchResult toResult(Row r, List<String> terms) {
    String[] lines = r.content().split("\n", -1);
    // Class-header chunks list member signatures after the declaration: those lines aren't file
    // lines.
    int mappable = r.kind().equals("CLASS_HEADER") ? r.endLine() - r.startLine() + 1 : lines.length;
    int best = 0;
    int bestHits = -1;
    for (int i = 0; i < lines.length; i++) {
      int hits = hits(lines[i], terms);
      if (hits > bestHits) {
        best = i;
        bestHits = hits;
      }
    }
    int from =
        lines.length <= SNIPPET_LINES
            ? 0
            : Math.max(0, Math.min(best - SNIPPET_LINES / 2, lines.length - SNIPPET_LINES));
    int to = Math.min(lines.length, from + SNIPPET_LINES);
    List<Highlight> highlights = new ArrayList<>();
    for (int i = from; i < to && i < mappable; i++) {
      String lower = lines[i].toLowerCase(Locale.ROOT);
      for (String t : terms) {
        if (t.length() < 2) continue;
        int at = lower.indexOf(t);
        while (at >= 0) {
          highlights.add(new Highlight(r.startLine() + i, at + 1, at + 1 + t.length()));
          at = lower.indexOf(t, at + t.length());
        }
      }
    }
    highlights.sort((a, b) ->
        a.line() != b.line()
            ? Integer.compare(a.line(), b.line())
            : Integer.compare(a.startCol(), b.startCol()));
    Set<String> sources = new LinkedHashSet<>(r.sources());
    String matchType =
        sources.contains("SYMBOL")
            ? "SYMBOL"
            : sources.contains("KEYWORD") && sources.contains("SEMANTIC")
                ? "BOTH"
                : sources.contains("SEMANTIC") ? "SEMANTIC" : "KEYWORD";
    int snippetStart = Math.min(r.startLine() + from, r.endLine());
    return new SearchResult(
        r.chunkId(),
        r.fileId(),
        r.path(),
        Math.max(r.startLine(), snippetStart),
        Math.max(
            Math.max(r.startLine(), snippetStart), Math.min(r.endLine(), r.startLine() + to - 1)),
        r.symbolId() == null ? null : new SymbolRef(r.symbolId(), r.symbolName(), r.symbolKind()),
        r.language(),
        String.join("\n", Arrays.copyOfRange(lines, from, to)),
        highlights.size() > 200 ? highlights.subList(0, 200) : highlights,
        Math.round(r.score() * 10_000) / 10_000.0,
        matchType);
  }

  private static int hits(String line, List<String> terms) {
    String lower = line.toLowerCase(Locale.ROOT);
    int n = 0;
    for (String t : terms) if (t.length() >= 2 && lower.contains(t)) n++;
    return n;
  }

  private static List<String> strings(@Nullable Array a) throws java.sql.SQLException {
    return a == null ? List.of() : List.of((String[]) a.getArray());
  }
}
