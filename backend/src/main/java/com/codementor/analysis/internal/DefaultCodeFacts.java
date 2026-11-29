package com.codementor.analysis.internal;

import com.codementor.analysis.CodeFacts;
import java.sql.Array;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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
            SELECT s.id, s.file_id, s.parent_id, s.kind, s.name, s.qualified_name, s.signature, s.start_line, s.end_line,
                   s.roles, ARRAY(SELECT jsonb_array_elements(s.annotations)->>'name') AS ann, s.doc, s.synthetic
            FROM symbol s JOIN project_file f ON f.id = s.file_id
            WHERE s.project_id = :p ORDER BY f.path, s.start_line, s.end_line DESC, s.qualified_name
            """)
        .param("p", projectId)
        .query((rs, n) ->
            new SymbolFact(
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
                rs.getBoolean("synthetic")))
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
