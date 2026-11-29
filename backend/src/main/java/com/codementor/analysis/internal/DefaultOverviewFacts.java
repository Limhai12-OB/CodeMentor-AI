package com.codementor.analysis.internal;

import com.codementor.analysis.OverviewFacts;
import com.codementor.analysis.SymbolSummary;
import com.codementor.shared.Page;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

@Service
class DefaultOverviewFacts implements OverviewFacts {

  private static final TypeReference<Map<String, Object>> MAP = new TypeReference<>() {};

  /** Symbol summary columns with a prefix so they can be joined (aliases s_*). */
  private static final String SYM =
      "s.id AS s_id, s.kind AS s_kind, s.name AS s_name, s.qualified_name AS s_qn, s.signature AS s_sig, s.file_id AS s_file,"
          + " sf.path AS s_path, s.start_line AS s_start, s.end_line AS s_end, s.roles AS s_roles, s.synthetic AS s_syn";

  private final JdbcClient jdbc;
  private final JsonMapper json;

  DefaultOverviewFacts(JdbcClient jdbc, JsonMapper json) {
    this.jdbc = jdbc;
    this.json = json;
  }

  @Override
  public List<TechnologyView> technologies(UUID projectId) {
    Map<UUID, List<Evidence>> evidence = new LinkedHashMap<>();
    jdbc.sql(
            """
            SELECT e.technology_id, e.file_id, f.path, e.line, e.detail FROM technology_evidence e
            JOIN technology t ON t.id = e.technology_id JOIN project_file f ON f.id = e.file_id
            WHERE t.project_id = :p ORDER BY f.path, e.line NULLS FIRST
            """)
        .param("p", projectId)
        .query((rs, n) ->
            evidence
                .computeIfAbsent(rs.getObject(1, UUID.class), k -> new ArrayList<>())
                .add(
                    new Evidence(
                        rs.getObject(2, UUID.class),
                        rs.getString(3),
                        (Integer) rs.getObject(4),
                        rs.getString(5))))
        .list();
    return jdbc.sql(
            """
            SELECT id, name, category, version, confidence FROM technology WHERE project_id = :p
            ORDER BY CASE category WHEN 'LANGUAGE' THEN 0 WHEN 'FRAMEWORK' THEN 1 WHEN 'DATA' THEN 2 WHEN 'BUILD' THEN 3
                     WHEN 'TESTING' THEN 4 WHEN 'RUNTIME' THEN 5 ELSE 6 END, name
            """)
        .param("p", projectId)
        .query((rs, n) ->
            new TechnologyView(
                rs.getString("name"),
                rs.getString("category"),
                rs.getString("version"),
                rs.getString("confidence"),
                evidence.getOrDefault(rs.getObject("id", UUID.class), List.of())))
        .list();
  }

  /** Per-file facts used to build the structure. */
  private record FileRow(
      String path,
      @Nullable String role,
      @Nullable String language,
      int loc,
      boolean ignored,
      boolean sensitive) {}

  @Override
  public List<StructureEntry> structure(UUID projectId) {
    List<FileRow> files =
        jdbc.sql(
                """
                SELECT path, role, language, coalesce(loc, 0), ignore_reason IS NOT NULL, sensitive_reason IS NOT NULL
                FROM project_file WHERE project_id = :p AND kind = 'FILE' ORDER BY path
                """)
            .param("p", projectId)
            .query((rs, n) ->
                new FileRow(
                    rs.getString(1),
                    rs.getString(2),
                    rs.getString(3),
                    rs.getInt(4),
                    rs.getBoolean(5),
                    rs.getBoolean(6)))
            .list();
    return structureOf(files);
  }

  /** Children of the root below a single wrapper folder; single-child directory chains collapse. */
  static List<StructureEntry> structureOf(List<FileRow> files) {
    if (files.isEmpty()) return List.of();
    String root = "";
    while (true) {
      String prefix = root;
      Set<String> heads = new LinkedHashSet<>();
      boolean fileAtLevel = false;
      for (FileRow f : files) {
        String rest = f.path().substring(prefix.length());
        int slash = rest.indexOf('/');
        if (slash < 0) fileAtLevel = true;
        else heads.add(rest.substring(0, slash));
      }
      if (fileAtLevel || heads.size() != 1) break;
      root = prefix + heads.iterator().next() + "/";
    }
    Map<String, List<FileRow>> groups = new TreeMap<>();
    for (FileRow f : files) {
      String rest = f.path().substring(root.length());
      int slash = rest.indexOf('/');
      groups
          .computeIfAbsent(slash < 0 ? "" : rest.substring(0, slash), k -> new ArrayList<>())
          .add(f);
    }
    List<StructureEntry> out = new ArrayList<>();
    for (Map.Entry<String, List<FileRow>> g : groups.entrySet()) {
      if (g.getKey().isEmpty()) {
        for (FileRow f : g.getValue()) out.add(entry(f.path(), false, List.of(f)));
        continue;
      }
      String dir = root + g.getKey() + "/";
      // Collapse while every file lies below the same single subdirectory.
      while (true) {
        String prefix = dir;
        Set<String> heads = new LinkedHashSet<>();
        boolean fileHere = false;
        for (FileRow f : g.getValue()) {
          String rest = f.path().substring(prefix.length());
          int slash = rest.indexOf('/');
          if (slash < 0) fileHere = true;
          else heads.add(rest.substring(0, slash));
        }
        if (fileHere || heads.size() != 1) break;
        dir = prefix + heads.iterator().next() + "/";
      }
      out.add(entry(dir, true, g.getValue()));
    }
    out.sort((a, b) ->
        a.directory() != b.directory() ? (a.directory() ? -1 : 1) : a.path().compareTo(b.path()));
    return out;
  }

  private static StructureEntry entry(String path, boolean directory, List<FileRow> files) {
    Map<String, Integer> roles = new LinkedHashMap<>();
    Map<String, Integer> languages = new LinkedHashMap<>();
    long loc = 0;
    int counted = 0;
    int ignored = 0;
    int sensitive = 0;
    for (FileRow f : files) {
      if (f.ignored()) {
        ignored++;
        continue;
      }
      if (f.sensitive()) sensitive++;
      counted++;
      loc += f.loc();
      if (f.role() != null) roles.merge(f.role(), 1, Integer::sum);
      if (f.language() != null) languages.merge(f.language(), 1, Integer::sum);
    }
    String role =
        roles.entrySet().stream()
            .max(
                Map.Entry.<String, Integer>comparingByValue()
                    .thenComparing(Map.Entry.comparingByKey()))
            .map(Map.Entry::getKey)
            .orElse(null);
    List<String> langs =
        languages.entrySet().stream()
            .sorted(
                Map.Entry.<String, Integer>comparingByValue()
                    .reversed()
                    .thenComparing(Map.Entry.comparingByKey()))
            .map(Map.Entry::getKey)
            .limit(4)
            .toList();
    return new StructureEntry(
        directory ? path.substring(0, path.length() - 1) : path,
        directory,
        role,
        counted,
        loc,
        langs,
        ignored,
        sensitive);
  }

  @Override
  public ModuleGraph modules(UUID projectId) {
    List<ModuleNode> nodes =
        jdbc.sql(
                """
                SELECT id, module_key, label, layer, file_count, loc, fan_in, fan_out, centrality FROM module_node
                WHERE project_id = :p ORDER BY centrality DESC, module_key
                """)
            .param("p", projectId)
            .query((rs, n) ->
                new ModuleNode(
                    rs.getObject(1, UUID.class),
                    rs.getString(2),
                    rs.getString(3),
                    rs.getString(4),
                    rs.getInt(5),
                    rs.getInt(6),
                    rs.getInt(7),
                    rs.getInt(8),
                    Math.round(rs.getDouble(9) * 10_000) / 10_000.0))
            .list();
    List<ModuleEdge> edges =
        jdbc.sql(
                "SELECT from_module_id, to_module_id, weight FROM module_edge WHERE project_id = :p ORDER BY weight DESC, from_module_id, to_module_id")
            .param("p", projectId)
            .query((rs, n) ->
                new ModuleEdge(
                    rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getInt(3)))
            .list();
    return new ModuleGraph(nodes, edges);
  }

  @Override
  public List<ModuleFile> moduleFiles(UUID projectId, UUID moduleId) {
    return jdbc.sql(
            """
            SELECT f.id, f.path, f.language, f.role, f.loc FROM project_file f
            WHERE f.project_id = :p AND f.module_node_id = :m ORDER BY f.path
            """)
        .param("p", projectId)
        .param("m", moduleId)
        .query((rs, n) ->
            new ModuleFile(
                rs.getObject(1, UUID.class),
                rs.getString(2),
                rs.getString(3),
                rs.getString(4),
                (Integer) rs.getObject(5)))
        .list();
  }

  @Override
  public List<EntryPoint> entryPoints(UUID projectId) {
    return jdbc.sql(
            "SELECT e.kind, e.file_id, f.path, e.detail::text AS detail, "
                + SYM
                + """
                 FROM entry_point e JOIN project_file f ON f.id = e.file_id
                 LEFT JOIN symbol s ON s.id = e.symbol_id LEFT JOIN project_file sf ON sf.id = s.file_id
                 WHERE e.project_id = :p ORDER BY CASE e.kind WHEN 'SPRING_BOOT_APP' THEN 0 ELSE 1 END, f.path
                """)
        .param("p", projectId)
        .query((rs, n) ->
            new EntryPoint(
                rs.getString("kind"),
                rs.getObject("file_id", UUID.class),
                rs.getString("path"),
                symbol(rs),
                json.readValue(rs.getString("detail"), MAP)))
        .list();
  }

  @Override
  public List<Route> routes(UUID projectId) {
    return jdbc.sql(
            "SELECT r.framework, r.http_method, r.path AS route_path, r.file_id, f.path AS file_path, r.line, "
                + SYM
                + """
                 FROM route r JOIN project_file f ON f.id = r.file_id
                 LEFT JOIN symbol s ON s.id = r.handler_symbol_id LEFT JOIN project_file sf ON sf.id = s.file_id
                 WHERE r.project_id = :p ORDER BY r.path, r.http_method NULLS FIRST
                """)
        .param("p", projectId)
        .query((rs, n) ->
            new Route(
                rs.getString("framework"),
                rs.getString("http_method"),
                rs.getString("route_path"),
                symbol(rs),
                rs.getObject("file_id", UUID.class),
                rs.getString("file_path"),
                (Integer) rs.getObject("line")))
        .list();
  }

  @Override
  public List<Dependency> dependencies(UUID projectId) {
    return jdbc.sql(
            """
            SELECT d.ecosystem, d.name, d.version, d.scope, d.manifest_file_id, f.path, d.line FROM external_dependency d
            JOIN project_file f ON f.id = d.manifest_file_id WHERE d.project_id = :p ORDER BY f.path, d.scope NULLS FIRST, d.name
            """)
        .param("p", projectId)
        .query((rs, n) ->
            new Dependency(
                rs.getString(1),
                rs.getString(2),
                rs.getString(3),
                rs.getString(4),
                rs.getObject(5, UUID.class),
                rs.getString(6),
                (Integer) rs.getObject(7)))
        .list();
  }

  @Override
  public Complexity complexity(UUID projectId, int limit) {
    List<FileMetric> largest =
        jdbc.sql(
                """
                SELECT id, path, loc FROM project_file WHERE project_id = :p AND kind = 'FILE' AND loc IS NOT NULL
                  AND ignore_reason IS NULL AND sensitive_reason IS NULL AND role = 'SOURCE'
                ORDER BY loc DESC, path LIMIT :n
                """)
            .param("p", projectId)
            .param("n", limit)
            .query((rs, n) ->
                new FileMetric(rs.getObject(1, UUID.class), rs.getString(2), rs.getInt(3)))
            .list();
    return new Complexity(
        largest,
        methodsBy(projectId, "s.loc", limit),
        methodsBy(projectId, "s.complexity", limit),
        keyComponents(projectId, limit));
  }

  /** {@code column} is one of two fixed expressions, never user input. */
  private List<SymbolMetric> methodsBy(UUID projectId, String column, int limit) {
    if (!column.equals("s.loc") && !column.equals("s.complexity"))
      throw new IllegalArgumentException(column);
    return jdbc.sql(
            "SELECT "
                + column
                + " AS value, "
                + SYM
                + " FROM symbol s JOIN project_file sf ON sf.id = s.file_id WHERE s.project_id = :p"
                + " AND s.kind IN ('METHOD', 'CONSTRUCTOR') AND NOT s.synthetic AND "
                + column
                + " IS NOT NULL"
                + " ORDER BY "
                + column
                + " DESC, s.qualified_name LIMIT :n")
        .param("p", projectId)
        .param("n", limit)
        .query((rs, n) -> new SymbolMetric(symbol(rs), rs.getInt("value")))
        .list();
  }

  @Override
  public List<SymbolMetric> keyComponents(UUID projectId, int limit) {
    return jdbc.sql(
            "SELECT count(DISTINCT u.file_id) AS value, "
                + SYM
                + """
                 FROM symbol_relation r JOIN symbol s ON s.id = r.to_symbol_id JOIN project_file sf ON sf.id = s.file_id
                 JOIN symbol u ON u.id = r.from_symbol_id
                 WHERE r.project_id = :p AND r.confidence IN ('EXACT', 'NAME_MATCH') AND r.kind <> 'ANNOTATED_WITH'
                   AND s.kind IN ('CLASS', 'INTERFACE', 'ENUM', 'RECORD', 'TYPE_ALIAS', 'COMPONENT', 'FUNCTION')
                   AND (s.parent_id IS NULL OR EXISTS (SELECT 1 FROM symbol m WHERE m.id = s.parent_id AND m.kind = 'MODULE'))
                   AND u.file_id <> s.file_id AND sf.role = 'SOURCE'
                 GROUP BY s.id, s.kind, s.name, s.qualified_name, s.signature, s.file_id, sf.path, s.start_line, s.end_line,
                          s.roles, s.synthetic
                 ORDER BY value DESC, s.qualified_name LIMIT :n
                """)
        .param("p", projectId)
        .param("n", limit)
        .query((rs, n) -> new SymbolMetric(symbol(rs), rs.getInt("value")))
        .list();
  }

  @Override
  public Page<Diagnostic> diagnostics(
      UUID projectId, @Nullable String stage, @Nullable String severity, int page, int size) {
    String where =
        " WHERE d.project_id = :p"
            + (stage == null ? "" : " AND d.stage = :stage")
            + (severity == null ? "" : " AND d.severity = :severity");
    var count =
        jdbc.sql("SELECT count(*) FROM processing_diagnostic d" + where).param("p", projectId);
    var list =
        jdbc.sql(
                "SELECT d.id, d.stage, d.severity, d.code, d.message, d.file_id, f.path, d.line, d.created_at"
                    + " FROM processing_diagnostic d LEFT JOIN project_file f ON f.id = d.file_id"
                    + where
                    + " ORDER BY CASE d.severity WHEN 'ERROR' THEN 0 WHEN 'WARNING' THEN 1 ELSE 2 END, f.path NULLS FIRST, d.line NULLS FIRST, d.id"
                    + " LIMIT :size OFFSET :offset")
            .param("p", projectId)
            .param("size", size)
            .param("offset", page * size);
    if (stage != null) {
      count = count.param("stage", stage);
      list = list.param("stage", stage);
    }
    if (severity != null) {
      count = count.param("severity", severity);
      list = list.param("severity", severity);
    }
    long total = count.query(Long.class).single();
    List<Diagnostic> items =
        list.query((rs, n) ->
                new Diagnostic(
                    rs.getObject(1, UUID.class),
                    rs.getString(2),
                    rs.getString(3),
                    rs.getString(4),
                    rs.getString(5),
                    rs.getObject(6, UUID.class),
                    rs.getString(7),
                    (Integer) rs.getObject(8),
                    rs.getTimestamp(9).toInstant()))
            .list();
    return Page.of(items, page, size, total);
  }

  private static @Nullable SymbolSummary symbol(ResultSet rs) throws SQLException {
    UUID id = rs.getObject("s_id", UUID.class);
    if (id == null) return null;
    java.sql.Array roles = rs.getArray("s_roles");
    return new SymbolSummary(
        id,
        rs.getString("s_kind"),
        rs.getString("s_name"),
        rs.getString("s_qn"),
        rs.getString("s_sig"),
        rs.getObject("s_file", UUID.class),
        rs.getString("s_path"),
        rs.getInt("s_start"),
        rs.getInt("s_end"),
        roles == null ? List.of() : List.of((String[]) roles.getArray()),
        rs.getBoolean("s_syn"));
  }
}
