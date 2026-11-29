package com.codementor.analysis.internal;

import com.codementor.analysis.internal.Facts.EntryPointRow;
import com.codementor.analysis.internal.Facts.FileDependencyRow;
import com.codementor.analysis.internal.Facts.RelationRow;
import com.codementor.analysis.internal.Facts.Resolved;
import com.codementor.analysis.internal.Facts.RouteRow;
import com.codementor.analysis.internal.Facts.SymbolRow;
import com.codementor.codeintel.CodeModel.FileAnalysis;
import com.codementor.codeintel.CodeModel.SymbolDecl;
import com.codementor.shared.Ids;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/** Writes analysis facts (replaced as a whole per run, one transaction) and the per-file cache. */
@Repository
class AnalysisRepository {

  private final JdbcClient jdbc;
  private final NamedParameterJdbcTemplate named;
  private final JsonMapper json;

  AnalysisRepository(JdbcClient jdbc, NamedParameterJdbcTemplate named, JsonMapper json) {
    this.jdbc = jdbc;
    this.named = named;
    this.json = json;
  }

  // ------------------------------------------------------------------ cache (DB §4.12)

  Optional<FileAnalysis> cached(String sha256, String language, String version) {
    Optional<String> hit =
        jdbc.sql(
                "UPDATE file_analysis_cache SET last_used_at = now() WHERE content_sha256 = :s AND language = :l"
                    + " AND analyzer_version = :v RETURNING result::text")
            .param("s", sha256)
            .param("l", language)
            .param("v", version)
            .query(String.class)
            .optional();
    return hit.map(text -> json.readValue(text, FileAnalysis.class));
  }

  void cache(String sha256, String language, String version, FileAnalysis analysis) {
    String text = json.writeValueAsString(analysis);
    jdbc.sql(
            """
            INSERT INTO file_analysis_cache (content_sha256, language, analyzer_version, result, byte_size)
            VALUES (:s, :l, :v, CAST(:r AS jsonb), :n) ON CONFLICT DO NOTHING
            """)
        .param("s", sha256)
        .param("l", language)
        .param("v", version)
        .param("r", text)
        .param("n", text.length())
        .update();
  }

  // ------------------------------------------------------------------ facts

  @Transactional
  void replaceFacts(
      UUID projectId,
      Resolved resolved,
      TechnologyDetector.Result technologies,
      ModuleGraph.Graph graph) {
    for (String table :
        List.of("route", "entry_point", "file_dependency", "technology", "external_dependency")) {
      jdbc.sql("DELETE FROM " + table + " WHERE project_id = :p").param("p", projectId).update();
    }
    jdbc.sql("UPDATE project_file SET module_node_id = NULL WHERE project_id = :p")
        .param("p", projectId)
        .update();
    jdbc.sql("DELETE FROM module_node WHERE project_id = :p").param("p", projectId).update();
    jdbc.sql("DELETE FROM symbol WHERE project_id = :p")
        .param("p", projectId)
        .update(); // relations cascade

    insertSymbols(projectId, resolved.symbols());
    insertRelations(projectId, resolved.relations());
    insertDependencies(projectId, resolved.dependencies());
    insertRoutes(projectId, resolved.routes());
    insertEntryPoints(projectId, resolved.entryPoints());
    insertTechnologies(projectId, technologies);
    insertModules(projectId, graph);
  }

  private void insertSymbols(UUID projectId, List<SymbolRow> symbols) {
    List<MapSqlParameterSource> batch = new ArrayList<>();
    for (SymbolRow s : symbols) {
      SymbolDecl d = s.decl();
      int start = Math.max(1, d.startLine());
      batch.add(
          new MapSqlParameterSource()
              .addValue("id", s.id())
              .addValue("project", projectId)
              .addValue("file", s.fileId())
              .addValue("parent", s.parentId())
              .addValue("kind", d.kind())
              .addValue("name", cut(d.name(), 255))
              .addValue("qn", cut(d.qualifiedName(), 1024))
              .addValue("sig", d.signature() == null ? null : cut(d.signature(), 1000))
              .addValue("start", start)
              .addValue("end", Math.max(start, d.endLine()))
              .addValue("mods", d.modifiers().toArray(String[]::new))
              .addValue("ann", json.writeValueAsString(d.annotations()))
              .addValue("roles", d.roles().toArray(String[]::new))
              .addValue("doc", d.doc() == null ? null : cut(d.doc(), 4000))
              .addValue("exported", d.exported())
              .addValue("synthetic", d.synthetic())
              .addValue("type", d.declaredType())
              .addValue("loc", d.loc())
              .addValue(
                  "params",
                  d.kind().equals("METHOD") || d.kind().equals("CONSTRUCTOR")
                      ? d.paramTypes().size()
                      : null)
              .addValue("cx", d.complexity()));
    }
    batch(
        """
        INSERT INTO symbol (id, project_id, file_id, parent_id, kind, name, qualified_name, signature, start_line, end_line,
                            modifiers, annotations, roles, doc, exported, synthetic, declared_type, loc, param_count, complexity)
        VALUES (:id, :project, :file, :parent, :kind, :name, :qn, :sig, :start, :end, :mods, CAST(:ann AS jsonb), :roles, :doc,
                :exported, :synthetic, :type, :loc, :params, :cx)
        """,
        batch);
  }

  private void insertRelations(UUID projectId, List<RelationRow> relations) {
    List<MapSqlParameterSource> rows = new ArrayList<>();
    List<MapSqlParameterSource> candidates = new ArrayList<>();
    for (RelationRow r : relations) {
      rows.add(
          new MapSqlParameterSource()
              .addValue("id", r.id())
              .addValue("project", projectId)
              .addValue("from", r.fromSymbolId())
              .addValue("kind", r.kind())
              .addValue("conf", r.confidence())
              .addValue("to", r.toSymbolId())
              .addValue("ext", r.toExternal())
              .addValue("file", r.sourceFileId())
              .addValue("line", r.sourceLine()));
      for (UUID c : r.candidates()) {
        candidates.add(new MapSqlParameterSource().addValue("r", r.id()).addValue("s", c));
      }
    }
    batch(
        """
        INSERT INTO symbol_relation (id, project_id, from_symbol_id, kind, confidence, to_symbol_id, to_external, source_file_id, source_line)
        VALUES (:id, :project, :from, :kind, :conf, :to, :ext, :file, :line)
        """,
        rows);
    batch(
        "INSERT INTO symbol_relation_candidate (relation_id, symbol_id) VALUES (:r, :s) ON CONFLICT DO NOTHING",
        candidates);
  }

  private void insertDependencies(UUID projectId, List<FileDependencyRow> deps) {
    List<MapSqlParameterSource> rows = new ArrayList<>();
    for (FileDependencyRow d : deps) {
      rows.add(
          new MapSqlParameterSource()
              .addValue("id", Ids.newId())
              .addValue("project", projectId)
              .addValue("from", d.fromFileId())
              .addValue("to", d.toFileId())
              .addValue("spec", cut(d.specifier(), 500))
              .addValue("kind", d.kind())
              .addValue("res", d.resolution())
              .addValue("pkg", d.externalPackage())
              .addValue("line", d.line()));
    }
    batch(
        """
        INSERT INTO file_dependency (id, project_id, from_file_id, to_file_id, raw_specifier, kind, resolution, external_package, line)
        VALUES (:id, :project, :from, :to, :spec, :kind, :res, :pkg, :line)
        """,
        rows);
  }

  private void insertRoutes(UUID projectId, List<RouteRow> routes) {
    List<MapSqlParameterSource> rows = new ArrayList<>();
    for (RouteRow r : routes) {
      rows.add(
          new MapSqlParameterSource()
              .addValue("id", Ids.newId())
              .addValue("project", projectId)
              .addValue("fw", r.framework())
              .addValue("method", r.httpMethod())
              .addValue("path", cut(r.path(), 500))
              .addValue("handler", r.handlerSymbolId())
              .addValue("file", r.fileId())
              .addValue("line", r.line()));
    }
    batch(
        """
        INSERT INTO route (id, project_id, framework, http_method, path, handler_symbol_id, file_id, line)
        VALUES (:id, :project, :fw, :method, :path, :handler, :file, :line)
        """,
        rows);
  }

  private void insertEntryPoints(UUID projectId, List<EntryPointRow> entries) {
    List<MapSqlParameterSource> rows = new ArrayList<>();
    for (EntryPointRow e : entries) {
      rows.add(
          new MapSqlParameterSource()
              .addValue("id", Ids.newId())
              .addValue("project", projectId)
              .addValue("kind", e.kind())
              .addValue("file", e.fileId())
              .addValue("symbol", e.symbolId())
              .addValue("detail", json.writeValueAsString(e.detail())));
    }
    batch(
        "INSERT INTO entry_point (id, project_id, kind, file_id, symbol_id, detail) VALUES (:id, :project, :kind, :file, :symbol, CAST(:detail AS jsonb))",
        rows);
  }

  private void insertTechnologies(UUID projectId, TechnologyDetector.Result result) {
    for (TechnologyDetector.Technology t : result.technologies()) {
      UUID id = Ids.newId();
      jdbc.sql(
              "INSERT INTO technology (id, project_id, name, category, version, confidence) VALUES (:id, :p, :n, :c, :v, :conf)")
          .param("id", id)
          .param("p", projectId)
          .param("n", t.name())
          .param("c", t.category())
          .param("v", t.version())
          .param("conf", t.confidence())
          .update();
      for (TechnologyDetector.Evidence e : t.evidence()) {
        jdbc.sql(
                "INSERT INTO technology_evidence (id, technology_id, file_id, line, detail) VALUES (:id, :t, :f, :l, :d)")
            .param("id", Ids.newId())
            .param("t", id)
            .param("f", e.fileId())
            .param("l", e.line())
            .param("d", cut(e.detail(), 200))
            .update();
      }
    }
    List<MapSqlParameterSource> rows = new ArrayList<>();
    for (TechnologyDetector.Dependency d : result.dependencies()) {
      rows.add(
          new MapSqlParameterSource()
              .addValue("id", Ids.newId())
              .addValue("project", projectId)
              .addValue("eco", d.ecosystem())
              .addValue("name", d.name())
              .addValue("version", d.version())
              .addValue("scope", d.scope())
              .addValue("file", d.manifestFileId())
              .addValue("line", d.line()));
    }
    batch(
        """
        INSERT INTO external_dependency (id, project_id, ecosystem, name, version, scope, manifest_file_id, line)
        VALUES (:id, :project, :eco, :name, :version, :scope, :file, :line) ON CONFLICT DO NOTHING
        """,
        rows);
  }

  private void insertModules(UUID projectId, ModuleGraph.Graph graph) {
    Map<String, UUID> ids = new HashMap<>();
    for (ModuleGraph.Node n : graph.nodes()) {
      UUID id = Ids.newId();
      ids.put(n.key(), id);
      jdbc.sql(
              """
              INSERT INTO module_node (id, project_id, module_key, label, layer, file_count, loc, fan_in, fan_out, centrality)
              VALUES (:id, :p, :k, :l, :layer, :fc, :loc, :fi, :fo, :c)
              """)
          .param("id", id)
          .param("p", projectId)
          .param("k", n.key())
          .param("l", n.label())
          .param("layer", n.layer())
          .param("fc", n.fileCount())
          .param("loc", n.loc())
          .param("fi", n.fanIn())
          .param("fo", n.fanOut())
          .param("c", n.centrality())
          .update();
    }
    for (ModuleGraph.Edge e : graph.edges()) {
      jdbc.sql(
              "INSERT INTO module_edge (from_module_id, to_module_id, project_id, weight) VALUES (:f, :t, :p, :w)")
          .param("f", ids.get(e.from()))
          .param("t", ids.get(e.to()))
          .param("p", projectId)
          .param("w", e.weight())
          .update();
    }
    List<MapSqlParameterSource> rows = new ArrayList<>();
    graph
        .moduleOfFile()
        .forEach((file, key) ->
            rows.add(new MapSqlParameterSource().addValue("f", file).addValue("m", ids.get(key))));
    batch("UPDATE project_file SET module_node_id = :m WHERE id = :f", rows);
  }

  private void batch(String sql, List<MapSqlParameterSource> rows) {
    for (int i = 0; i < rows.size(); i += 1000) {
      named.batchUpdate(
          sql,
          rows.subList(i, Math.min(i + 1000, rows.size())).toArray(MapSqlParameterSource[]::new));
    }
  }

  private static String cut(String s, int max) {
    return s.length() <= max ? s : s.substring(0, max - 3) + "...";
  }
}
