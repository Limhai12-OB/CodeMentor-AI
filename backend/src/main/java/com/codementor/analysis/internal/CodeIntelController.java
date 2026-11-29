package com.codementor.analysis.internal;

import com.codementor.shared.ApiException;
import com.codementor.shared.ApiPaths;
import com.codementor.shared.ErrorCode;
import com.codementor.shared.Page;
import com.codementor.workspace.PathGuard;
import com.codementor.workspace.PathRules;
import com.codementor.workspace.TextFiles;
import com.codementor.workspace.UnsafePathException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.io.IOException;
import java.nio.file.Files;
import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * Code-intelligence API (API_CONTRACTS.md §6.1): outline, symbols, detail, relations, definition.
 */
@RestController
@Validated
@Tag(name = "Code intelligence")
@RequestMapping(ApiPaths.V1 + "/projects/{projectId}")
class CodeIntelController {

  @Schema(name = "SymbolSummary")
  record SymbolSummary(
      UUID id,
      String kind,
      String name,
      String qualifiedName,
      @Nullable String signature,
      UUID fileId,
      String path,
      int startLine,
      int endLine,
      List<String> roles,
      boolean synthetic) {}

  @Schema(name = "SymbolNode")
  record SymbolNode(
      UUID id,
      String kind,
      String name,
      String qualifiedName,
      @Nullable String signature,
      UUID fileId,
      String path,
      int startLine,
      int endLine,
      List<String> roles,
      boolean synthetic,
      List<SymbolNode> children) {}

  @Schema(name = "SymbolAnnotation")
  record Annotation(String name, Map<String, Object> values, int line) {}

  @Schema(name = "RouteView")
  record RouteView(
      @Nullable String httpMethod, String path, String framework, @Nullable Integer line) {}

  @Schema(name = "SymbolDetail")
  record SymbolDetail(
      UUID id,
      String kind,
      String name,
      String qualifiedName,
      @Nullable String signature,
      UUID fileId,
      String path,
      int startLine,
      int endLine,
      List<String> roles,
      boolean synthetic,
      List<Annotation> annotations,
      List<String> modifiers,
      @Nullable String doc,
      @Nullable SymbolSummary parent,
      List<RouteView> routes,
      Map<String, Long> relationCounts,
      @Nullable Integer complexity,
      @Nullable Integer loc) {}

  /** One of: {@code symbol}, {@code external}, {@code candidates}, {@code unresolved} is set. */
  @Schema(name = "RelationTarget")
  record Target(
      @Nullable SymbolSummary symbol,
      @Nullable String external,
      @Nullable List<SymbolSummary> candidates,
      @Nullable String unresolved) {}

  @Schema(name = "Relation")
  record Relation(
      UUID id,
      String kind,
      String direction,
      String confidence,
      Target target,
      @Nullable Integer sourceLine) {}

  @Schema(name = "Location")
  record Location(UUID fileId, String path, int startLine, int endLine, @Nullable UUID symbolId) {}

  private static final List<String> CONFIDENCE =
      List.of("EXACT", "NAME_MATCH", "AMBIGUOUS", "UNRESOLVED");
  private static final Set<String> KINDS =
      Set.of(
          "PACKAGE",
          "CLASS",
          "INTERFACE",
          "ENUM",
          "RECORD",
          "ANNOTATION_TYPE",
          "METHOD",
          "CONSTRUCTOR",
          "FIELD",
          "ENUM_CONSTANT",
          "FUNCTION",
          "TYPE_ALIAS",
          "COMPONENT",
          "VARIABLE",
          "MODULE");
  private static final String COLUMNS =
      "s.id, s.kind, s.name, s.qualified_name, s.signature, s.file_id, f.path, s.start_line, s.end_line, s.roles, s.synthetic";
  private static final TypeReference<List<Annotation>> ANNOTATIONS = new TypeReference<>() {};

  private final JdbcClient jdbc;
  private final JsonMapper json;
  private final PathGuard guard;

  CodeIntelController(JdbcClient jdbc, JsonMapper json, PathGuard guard) {
    this.jdbc = jdbc;
    this.json = json;
    this.guard = guard;
  }

  @GetMapping("/files/outline")
  @Operation(operationId = "getFileOutline", summary = "Symbols of a file as a tree")
  List<SymbolNode> outline(@PathVariable UUID projectId, @RequestParam String path) {
    requireProject(projectId);
    String normalized = normalize(path);
    List<SymbolSummary> flat =
        jdbc.sql(
                "SELECT "
                    + COLUMNS
                    + ", s.parent_id FROM symbol s JOIN project_file f ON f.id = s.file_id"
                    + " WHERE s.project_id = :p AND f.path = :path ORDER BY s.start_line, s.end_line DESC, s.name")
            .param("p", projectId)
            .param("path", normalized)
            .query(CodeIntelController::summary)
            .list();
    Map<UUID, UUID> parents = new LinkedHashMap<>();
    jdbc.sql(
            "SELECT s.id, s.parent_id FROM symbol s JOIN project_file f ON f.id = s.file_id WHERE s.project_id = :p AND f.path = :path")
        .param("p", projectId)
        .param("path", normalized)
        .query((rs, n) -> parents.put(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class)))
        .list();
    return children(null, flat, parents);
  }

  @GetMapping("/symbols")
  @Operation(operationId = "searchSymbols", summary = "Find symbols by name, kind, role or path")
  Page<SymbolSummary> symbols(
      @PathVariable UUID projectId,
      @RequestParam(required = false) @Nullable String q,
      @RequestParam(required = false) @Nullable String kind,
      @RequestParam(required = false) @Nullable String role,
      @RequestParam(required = false) @Nullable String path,
      @RequestParam(defaultValue = "0") @Min(0) @Max(10_000) int page,
      @RequestParam(defaultValue = "50") @Min(1) @Max(200) int size) {
    requireProject(projectId);
    if (kind != null && !KINDS.contains(kind)) {
      throw new ApiException(ErrorCode.VALIDATION_FAILED, "Unknown symbol kind.");
    }
    String where =
        " FROM symbol s JOIN project_file f ON f.id = s.file_id WHERE s.project_id = :p"
            + " AND (:q::text IS NULL OR lower(s.name) LIKE :like)"
            + " AND (:kind::text IS NULL OR s.kind = :kind)"
            + " AND (:role::text IS NULL OR :role = ANY(s.roles))"
            + " AND (:path::text IS NULL OR f.path = :path OR f.path LIKE :pathPrefix)";
    String like =
        q == null
            ? null
            : "%"
                + q.toLowerCase().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
                + "%";
    String normalizedPath = path == null || path.isBlank() ? null : normalize(path);
    var count =
        jdbc.sql("SELECT count(*)" + where)
            .param("p", projectId)
            .param("q", q)
            .param("like", like)
            .param("kind", kind)
            .param("role", role)
            .param("path", normalizedPath)
            .param("pathPrefix", normalizedPath == null ? null : normalizedPath + "/%")
            .query(Long.class)
            .single();
    List<SymbolSummary> items =
        jdbc.sql(
                "SELECT "
                    + COLUMNS
                    + where
                    + " ORDER BY (lower(s.name) = lower(coalesce(:q, ''))) DESC, s.synthetic, lower(s.name), s.qualified_name"
                    + " LIMIT :limit OFFSET :offset")
            .param("p", projectId)
            .param("q", q)
            .param("like", like)
            .param("kind", kind)
            .param("role", role)
            .param("path", normalizedPath)
            .param("pathPrefix", normalizedPath == null ? null : normalizedPath + "/%")
            .param("limit", size)
            .param("offset", page * size)
            .query(CodeIntelController::summary)
            .list();
    return Page.of(items, page, size, count);
  }

  @GetMapping("/symbols/{symbolId}")
  @Operation(
      operationId = "getSymbol",
      summary = "Symbol details: annotations, doc, parent, routes, relation counts")
  SymbolDetail symbol(@PathVariable UUID projectId, @PathVariable UUID symbolId) {
    record Row(
        SymbolSummary s,
        String annotations,
        List<String> modifiers,
        String doc,
        UUID parentId,
        Integer complexity,
        Integer loc) {}
    Row row =
        jdbc.sql(
                "SELECT "
                    + COLUMNS
                    + ", s.annotations::text AS ann, s.modifiers, s.doc, s.parent_id, s.complexity, s.loc"
                    + " FROM symbol s JOIN project_file f ON f.id = s.file_id WHERE s.project_id = :p AND s.id = :id")
            .param("p", projectId)
            .param("id", symbolId)
            .query((rs, n) ->
                new Row(
                    summary(rs, n),
                    rs.getString("ann"),
                    array(rs.getArray("modifiers")),
                    rs.getString("doc"),
                    rs.getObject("parent_id", UUID.class),
                    (Integer) rs.getObject("complexity"),
                    (Integer) rs.getObject("loc")))
            .optional()
            .orElseThrow(CodeIntelController::symbolNotFound);
    SymbolSummary parent = row.parentId() == null ? null : find(projectId, row.parentId());
    List<RouteView> routes =
        jdbc.sql(
                "SELECT http_method, path, framework, line FROM route WHERE project_id = :p AND handler_symbol_id = :id ORDER BY path")
            .param("p", projectId)
            .param("id", symbolId)
            .query((rs, n) ->
                new RouteView(
                    rs.getString(1), rs.getString(2), rs.getString(3), (Integer) rs.getObject(4)))
            .list();
    Map<String, Long> counts = new LinkedHashMap<>();
    jdbc.sql(
            """
            SELECT kind || ':' || CASE WHEN from_symbol_id = :id THEN 'OUTGOING' ELSE 'INCOMING' END AS k, count(*)
            FROM symbol_relation WHERE project_id = :p AND (from_symbol_id = :id OR to_symbol_id = :id) AND kind <> 'ANNOTATED_WITH'
            GROUP BY 1 ORDER BY 1
            """)
        .param("p", projectId)
        .param("id", symbolId)
        .query((rs, n) -> counts.put(rs.getString(1), rs.getLong(2)))
        .list();
    SymbolSummary s = row.s();
    return new SymbolDetail(
        s.id(),
        s.kind(),
        s.name(),
        s.qualifiedName(),
        s.signature(),
        s.fileId(),
        s.path(),
        s.startLine(),
        s.endLine(),
        s.roles(),
        s.synthetic(),
        json.readValue(row.annotations(), ANNOTATIONS),
        row.modifiers(),
        row.doc(),
        parent,
        routes,
        counts,
        row.complexity(),
        row.loc());
  }

  @GetMapping("/symbols/{symbolId}/relations")
  @Operation(
      operationId = "getSymbolRelations",
      summary = "Relationships with confidence (EXACT / NAME_MATCH / AMBIGUOUS / UNRESOLVED)")
  List<Relation> relations(
      @PathVariable UUID projectId,
      @PathVariable UUID symbolId,
      @RequestParam(defaultValue = "BOTH") String direction,
      @RequestParam(required = false) @Nullable List<String> kind,
      @RequestParam(defaultValue = "UNRESOLVED") String minConfidence) {
    find(projectId, symbolId);
    if (!Set.of("BOTH", "OUTGOING", "INCOMING").contains(direction)
        || !CONFIDENCE.contains(minConfidence)) {
      throw new ApiException(
          ErrorCode.VALIDATION_FAILED,
          "direction must be BOTH, OUTGOING or INCOMING; minConfidence one of " + CONFIDENCE);
    }
    List<String> allowed = CONFIDENCE.subList(0, CONFIDENCE.indexOf(minConfidence) + 1);
    String[] kinds = kind == null || kind.isEmpty() ? null : kind.toArray(String[]::new);
    record Row(
        UUID id,
        String kind,
        String direction,
        String confidence,
        UUID other,
        String external,
        Integer line) {}
    List<Row> rows =
        jdbc.sql(
                """
                SELECT r.id, r.kind, CASE WHEN r.from_symbol_id = :id THEN 'OUTGOING' ELSE 'INCOMING' END AS dir, r.confidence,
                       CASE WHEN r.from_symbol_id = :id THEN r.to_symbol_id ELSE r.from_symbol_id END AS other,
                       r.to_external, r.source_line
                FROM symbol_relation r
                WHERE r.project_id = :p AND r.kind <> 'ANNOTATED_WITH'
                  AND ((:dir IN ('BOTH', 'OUTGOING') AND r.from_symbol_id = :id) OR (:dir IN ('BOTH', 'INCOMING') AND r.to_symbol_id = :id))
                  AND r.confidence = ANY(:allowed) AND (CAST(:kinds AS text[]) IS NULL OR r.kind = ANY(:kinds))
                ORDER BY dir DESC, r.kind, r.source_line, r.id
                """)
            .param("p", projectId)
            .param("id", symbolId)
            .param("dir", direction)
            .param("allowed", allowed.toArray(String[]::new))
            .param("kinds", kinds)
            .query((rs, n) ->
                new Row(
                    rs.getObject(1, UUID.class),
                    rs.getString(2),
                    rs.getString(3),
                    rs.getString(4),
                    rs.getObject(5, UUID.class),
                    rs.getString(6),
                    (Integer) rs.getObject(7)))
            .list();
    List<Relation> out = new ArrayList<>();
    for (Row r : rows) {
      Target target;
      if (r.other() != null) {
        target = new Target(find(projectId, r.other()), null, null, null);
      } else if (r.confidence().equals("AMBIGUOUS")) {
        List<SymbolSummary> candidates =
            jdbc.sql(
                    "SELECT "
                        + COLUMNS
                        + " FROM symbol_relation_candidate c JOIN symbol s ON s.id = c.symbol_id"
                        + " JOIN project_file f ON f.id = s.file_id WHERE c.relation_id = :r ORDER BY s.qualified_name")
                .param("r", r.id())
                .query(CodeIntelController::summary)
                .list();
        target = new Target(null, null, candidates, null);
      } else if (r.external() != null && looksExternal(r.external())) {
        target = new Target(null, r.external(), null, null);
      } else {
        target = new Target(null, null, null, r.external() == null ? "?" : r.external());
      }
      out.add(new Relation(r.id(), r.kind(), r.direction(), r.confidence(), target, r.line()));
    }
    return out;
  }

  @GetMapping("/definition")
  @Operation(
      operationId = "getDefinition",
      summary = "Where the identifier at a position is declared (resolved relations only)")
  Location definition(
      @PathVariable UUID projectId,
      @RequestParam String path,
      @RequestParam @Min(1) int line,
      @RequestParam(defaultValue = "1") @Min(1) int column) {
    requireProject(projectId);
    String normalized = normalize(path);
    String identifier = identifierAt(projectId, normalized, line, column);
    if (identifier == null) throw definitionNotFound();
    // A declaration at this position: the symbol itself.
    List<Location> declared =
        jdbc.sql(
                """
                SELECT s.file_id, f.path, s.start_line, s.end_line, s.id FROM symbol s JOIN project_file f ON f.id = s.file_id
                WHERE s.project_id = :p AND f.path = :path AND s.name = :name AND s.start_line <= :line AND s.end_line >= :line
                  AND NOT s.synthetic ORDER BY s.end_line - s.start_line LIMIT 1
                """)
            .param("p", projectId)
            .param("path", normalized)
            .param("name", identifier)
            .param("line", line)
            .query((rs, n) ->
                new Location(
                    rs.getObject(1, UUID.class),
                    rs.getString(2),
                    rs.getInt(3),
                    rs.getInt(4),
                    rs.getObject(5, UUID.class)))
            .list();
    // A resolved reference on this line whose target has this name (methods, types, constructors).
    List<Location> referenced =
        jdbc.sql(
                """
                SELECT t.file_id, tf.path, t.start_line, t.end_line, t.id FROM symbol_relation r
                JOIN project_file f ON f.id = r.source_file_id JOIN symbol t ON t.id = r.to_symbol_id
                JOIN project_file tf ON tf.id = t.file_id
                WHERE r.project_id = :p AND f.path = :path AND r.source_line = :line AND r.to_symbol_id IS NOT NULL
                  AND (t.name = :name OR (t.kind = 'CONSTRUCTOR' AND t.name = :name))
                ORDER BY CASE r.confidence WHEN 'EXACT' THEN 0 ELSE 1 END, t.qualified_name LIMIT 1
                """)
            .param("p", projectId)
            .param("path", normalized)
            .param("line", line)
            .param("name", identifier)
            .query((rs, n) ->
                new Location(
                    rs.getObject(1, UUID.class),
                    rs.getString(2),
                    rs.getInt(3),
                    rs.getInt(4),
                    rs.getObject(5, UUID.class)))
            .list();
    if (!referenced.isEmpty()) return referenced.getFirst();
    if (!declared.isEmpty() && declared.getFirst().startLine() == line) return declared.getFirst();
    throw definitionNotFound();
  }

  // ------------------------------------------------------------------ helpers

  private @Nullable String identifierAt(UUID projectId, String path, int line, int column) {
    try {
      var resolved = guard.resolve(projectId, path);
      if (resolved.directory()) return null;
      String encoding =
          jdbc.sql(
                  "SELECT encoding FROM project_file WHERE project_id = :p AND path = :path AND NOT is_sensitive AND NOT is_binary")
              .param("p", projectId)
              .param("path", path)
              .query(String.class)
              .optional()
              .orElse(null);
      if (encoding == null) return null;
      String[] lines =
          TextFiles.decode(Files.readAllBytes(resolved.path()), encoding).split("\\R", -1);
      if (line > lines.length) return null;
      String text = lines[line - 1];
      int i = Math.min(Math.max(column - 1, 0), Math.max(text.length() - 1, 0));
      if (text.isEmpty() || !Character.isJavaIdentifierPart(text.charAt(i))) return null;
      int start = i, end = i;
      while (start > 0 && Character.isJavaIdentifierPart(text.charAt(start - 1))) start--;
      while (end < text.length() && Character.isJavaIdentifierPart(text.charAt(end))) end++;
      return text.substring(start, end);
    } catch (PathGuard.Denied | IOException e) {
      return null;
    }
  }

  private static List<SymbolNode> children(
      @Nullable UUID parent, List<SymbolSummary> flat, Map<UUID, UUID> parents) {
    List<SymbolNode> out = new ArrayList<>();
    for (SymbolSummary s : flat) {
      UUID p = parents.get(s.id());
      if ((parent == null && p == null) || (parent != null && parent.equals(p))) {
        out.add(
            new SymbolNode(
                s.id(),
                s.kind(),
                s.name(),
                s.qualifiedName(),
                s.signature(),
                s.fileId(),
                s.path(),
                s.startLine(),
                s.endLine(),
                s.roles(),
                s.synthetic(),
                children(s.id(), flat, parents)));
      }
    }
    return out;
  }

  private SymbolSummary find(UUID projectId, UUID symbolId) {
    return jdbc.sql(
            "SELECT "
                + COLUMNS
                + " FROM symbol s JOIN project_file f ON f.id = s.file_id WHERE s.project_id = :p AND s.id = :id")
        .param("p", projectId)
        .param("id", symbolId)
        .query(CodeIntelController::summary)
        .optional()
        .orElseThrow(CodeIntelController::symbolNotFound);
  }

  private void requireProject(UUID projectId) {
    if (jdbc.sql("SELECT count(*) FROM project WHERE id = :p")
            .param("p", projectId)
            .query(Long.class)
            .single()
        == 0) {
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

  /**
   * External names are qualified (contain a dot) — e.g. java.time.Clock#now; anything else is just
   * unresolved.
   */
  private static boolean looksExternal(String name) {
    return name.contains(".") && !name.contains("(") && !name.contains(" ");
  }

  static SymbolSummary summary(ResultSet rs, int n) throws SQLException {
    return new SymbolSummary(
        rs.getObject("id", UUID.class),
        rs.getString("kind"),
        rs.getString("name"),
        rs.getString("qualified_name"),
        rs.getString("signature"),
        rs.getObject("file_id", UUID.class),
        rs.getString("path"),
        rs.getInt("start_line"),
        rs.getInt("end_line"),
        array(rs.getArray("roles")),
        rs.getBoolean("synthetic"));
  }

  private static List<String> array(@Nullable Array a) throws SQLException {
    return a == null ? List.of() : Arrays.asList((String[]) a.getArray());
  }

  private static ApiException symbolNotFound() {
    return new ApiException(
        ErrorCode.SYMBOL_NOT_FOUND,
        "This symbol doesn't exist (the project may have been re-analyzed).");
  }

  private static ApiException definitionNotFound() {
    return new ApiException(
        ErrorCode.DEFINITION_NOT_FOUND, "No project definition found at this position.");
  }
}
