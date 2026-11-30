package com.codementor.analysis.internal;

import com.codementor.analysis.CodeFacts;
import java.sql.Array;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

@Service
class DefaultCodeFacts implements CodeFacts {

  private final JdbcClient jdbc;

  DefaultCodeFacts(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public List<SymbolFact> symbols(UUID projectId) {
    return jdbc.sql(
            """
            SELECT %s
            FROM symbol s JOIN project_file f ON f.id = s.file_id
            WHERE s.project_id = :p ORDER BY f.path, s.start_line, s.end_line DESC, s.qualified_name
            """
                .formatted(FACT_COLUMNS))
        .param("p", projectId)
        .query(DefaultCodeFacts::fact)
        .list();
  }

  static final String FACT_COLUMNS =
      """
      s.id, s.file_id, s.parent_id, s.kind, s.name, s.qualified_name, s.signature, s.start_line, s.end_line,
      s.roles, ARRAY(SELECT jsonb_array_elements(s.annotations)->>'name') AS ann, s.doc, s.synthetic\
      """;

  private static SymbolFact fact(java.sql.ResultSet rs, int n) throws SQLException {
    return new SymbolFact(
        rs.getObject("id", UUID.class),
        rs.getObject("file_id", UUID.class),
        rs.getObject("parent_id", UUID.class),
        rs.getString("kind"),
        rs.getString("name"),
        rs.getString("qualified_name"),
        rs.getString("signature"),
        rs.getInt("start_line"),
        rs.getInt("end_line"),
        array(rs.getArray("roles")),
        array(rs.getArray("ann")),
        rs.getString("doc"),
        rs.getBoolean("synthetic"));
  }

  @Override
  public Optional<SymbolFact> symbol(UUID projectId, UUID symbolId) {
    return jdbc.sql(
            "SELECT " + FACT_COLUMNS + " FROM symbol s WHERE s.project_id = :p AND s.id = :s")
        .param("p", projectId)
        .param("s", symbolId)
        .query(DefaultCodeFacts::fact)
        .optional();
  }

  @Override
  public List<SymbolFact> fileSymbols(UUID projectId, UUID fileId) {
    return jdbc.sql(
            "SELECT "
                + FACT_COLUMNS
                + " FROM symbol s WHERE s.project_id = :p AND s.file_id = :f"
                + " ORDER BY s.start_line, s.end_line DESC, s.qualified_name")
        .param("p", projectId)
        .param("f", fileId)
        .query(DefaultCodeFacts::fact)
        .list();
  }

  @Override
  public Optional<SymbolFact> enclosing(UUID projectId, UUID fileId, int start, int end) {
    return jdbc.sql(
            "SELECT "
                + FACT_COLUMNS
                + " FROM symbol s WHERE s.project_id = :p AND s.file_id = :f AND NOT s.synthetic"
                + " AND s.start_line <= :a AND s.end_line >= :b"
                + " ORDER BY s.end_line - s.start_line, s.start_line DESC LIMIT 1")
        .param("p", projectId)
        .param("f", fileId)
        .param("a", start)
        .param("b", end)
        .query(DefaultCodeFacts::fact)
        .optional();
  }

  @Override
  public List<Relation> relations(UUID projectId, UUID symbolId, int limit) {
    record Raw(String kind, String dir, String conf, UUID other, String ext, Integer line) {}
    List<Raw> raw =
        jdbc.sql(
                """
                SELECT kind, dir, confidence, other, ext, line FROM (
                  SELECT r.kind, 'OUT' AS dir, r.confidence, r.to_symbol_id AS other, r.to_external AS ext, r.source_line AS line,
                         CASE r.kind WHEN 'CALLS' THEN 1 WHEN 'INJECTS' THEN 3 WHEN 'EXTENDS' THEN 4 WHEN 'IMPLEMENTS' THEN 4
                                     WHEN 'MAPS_ENTITY' THEN 5 WHEN 'REPOSITORY_FOR' THEN 5 ELSE 6 END AS prio
                  FROM symbol_relation r
                  WHERE r.project_id = :p AND r.from_symbol_id = :s AND r.confidence <> 'UNRESOLVED' AND r.kind <> 'ANNOTATED_WITH'
                  UNION ALL
                  SELECT r.kind, 'IN', r.confidence, r.from_symbol_id, NULL, r.source_line,
                         CASE r.kind WHEN 'CALLS' THEN 2 WHEN 'INJECTS' THEN 3 WHEN 'EXTENDS' THEN 4 WHEN 'IMPLEMENTS' THEN 4 ELSE 6 END
                  FROM symbol_relation r
                  WHERE r.project_id = :p AND r.to_symbol_id = :s AND r.confidence IN ('EXACT', 'NAME_MATCH') AND r.kind <> 'ANNOTATED_WITH'
                ) x ORDER BY prio, CASE confidence WHEN 'EXACT' THEN 0 WHEN 'NAME_MATCH' THEN 1 ELSE 2 END, line NULLS LAST, kind
                LIMIT :n
                """)
            .param("p", projectId)
            .param("s", symbolId)
            .param("n", limit)
            .query((rs, n) ->
                new Raw(
                    rs.getString(1),
                    rs.getString(2),
                    rs.getString(3),
                    rs.getObject(4, UUID.class),
                    rs.getString(5),
                    (Integer) rs.getObject(6)))
            .list();
    Map<UUID, com.codementor.analysis.SymbolSummary> others = new java.util.HashMap<>();
    summaries(
            projectId,
            raw.stream().map(Raw::other).filter(java.util.Objects::nonNull).distinct().toList())
        .forEach(x -> others.put(x.id(), x));
    return raw.stream()
        .map(r ->
            new Relation(
                r.kind(),
                r.dir(),
                r.conf(),
                r.other() == null ? null : others.get(r.other()),
                r.ext(),
                r.line()))
        .toList();
  }

  @Override
  public List<FileLink> fileLinks(UUID projectId, UUID fileId, int limit) {
    return jdbc.sql(
            """
            (SELECT 'OUT' AS dir, f.id, f.path FROM file_dependency d JOIN project_file f ON f.id = d.to_file_id
             WHERE d.project_id = :p AND d.from_file_id = :f AND d.resolution = 'RESOLVED' AND NOT f.is_sensitive
             GROUP BY f.id, f.path ORDER BY f.path LIMIT :n)
            UNION ALL
            (SELECT 'IN', f.id, f.path FROM file_dependency d JOIN project_file f ON f.id = d.from_file_id
             WHERE d.project_id = :p AND d.to_file_id = :f AND NOT f.is_sensitive
             GROUP BY f.id, f.path ORDER BY f.path LIMIT :n)
            """)
        .param("p", projectId)
        .param("f", fileId)
        .param("n", limit)
        .query(
            (rs, n) -> new FileLink(rs.getString(1), rs.getObject(2, UUID.class), rs.getString(3)))
        .list();
  }

  @Override
  public List<com.codementor.analysis.SymbolSummary> summaries(
      UUID projectId, List<UUID> symbolIds) {
    if (symbolIds.isEmpty()) return List.of();
    Map<UUID, com.codementor.analysis.SymbolSummary> byId = new java.util.HashMap<>();
    jdbc.sql(
            "SELECT "
                + CodeIntelController.COLUMNS
                + " FROM symbol s JOIN project_file f ON f.id = s.file_id WHERE s.project_id = :p AND s.id = ANY(:ids)")
        .param("p", projectId)
        .param("ids", symbolIds.toArray(UUID[]::new))
        .query(CodeIntelController::summary)
        .list()
        .forEach(x -> byId.put(x.id(), x));
    return symbolIds.stream().map(byId::get).filter(java.util.Objects::nonNull).toList();
  }

  @Override
  public Map<UUID, List<UUID>> related(UUID projectId) {
    Map<UUID, List<UUID>> out = new LinkedHashMap<>();
    jdbc.sql(
            """
            SELECT sym, other FROM (
              SELECT r.from_symbol_id AS sym, r.to_symbol_id AS other,
                     CASE r.kind WHEN 'CALLS' THEN 1 WHEN 'INJECTS' THEN 3 WHEN 'EXTENDS' THEN 4 WHEN 'IMPLEMENTS' THEN 4
                                 WHEN 'MAPS_ENTITY' THEN 5 WHEN 'REPOSITORY_FOR' THEN 5 ELSE 6 END AS prio
              FROM symbol_relation r
              WHERE r.project_id = :p AND r.to_symbol_id IS NOT NULL AND r.confidence IN ('EXACT', 'NAME_MATCH')
                AND r.kind <> 'ANNOTATED_WITH'
              UNION ALL
              SELECT r.to_symbol_id, r.from_symbol_id, 2
              FROM symbol_relation r
              WHERE r.project_id = :p AND r.to_symbol_id IS NOT NULL AND r.kind = 'CALLS' AND r.confidence IN ('EXACT', 'NAME_MATCH')
            ) x WHERE sym <> other ORDER BY sym, prio, other
            """)
        .param("p", projectId)
        .query((rs, n) -> {
          List<UUID> list =
              out.computeIfAbsent(rs.getObject(1, UUID.class), k -> new ArrayList<>());
          UUID other = rs.getObject(2, UUID.class);
          if (list.size() < 10 && !list.contains(other)) list.add(other);
          return null;
        })
        .list();
    return out;
  }

  private static List<String> array(Array a) throws SQLException {
    return a == null ? List.of() : Arrays.asList((String[]) a.getArray());
  }
}
