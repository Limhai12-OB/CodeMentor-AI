package com.codementor.learning.internal;

import com.codementor.learning.internal.ConceptCatalogue.Concept;
import com.codementor.learning.internal.ConceptCatalogue.Match;
import java.sql.Array;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Deterministic concept candidates (LESSON_GENERATION.md §2, FR-052): evaluates the catalogue's
 * fact patterns over the project's symbols (sensitive and ignored files excluded) and picks up to 5
 * anchors per concept, ranked by centrality (fan-in) then clarity (shorter symbols and names
 * first). Anchor ids {@code A1…An} are unique across the project for the model.
 */
@Component
class CandidateBuilder {

  static final int MAX_ANCHORS = 5;

  /** The facts of one symbol that rules look at. */
  record SymbolInfo(
      UUID id,
      UUID fileId,
      String path,
      @Nullable String language,
      @Nullable String fileRole,
      String kind,
      String name,
      String qualifiedName,
      @Nullable String signature,
      int startLine,
      int endLine,
      List<String> roles,
      List<String> annotations,
      List<String> modifiers,
      @Nullable String declaredType,
      int loc,
      int fanIn,
      List<String> outgoingKinds,
      List<String> hooks,
      List<String> routeFrameworks,
      boolean synthetic) {}

  record Anchor(
      String ref,
      UUID fileId,
      String path,
      @Nullable UUID symbolId,
      @Nullable String symbol,
      @Nullable String signature,
      int startLine,
      int endLine) {}

  record Candidate(
      String key,
      String label,
      String ruleId,
      String difficulty,
      String technology,
      List<String> prerequisites,
      double weight,
      List<Anchor> anchors) {}

  private final ConceptCatalogue catalogue;
  private final JdbcClient jdbc;

  CandidateBuilder(ConceptCatalogue catalogue, JdbcClient jdbc) {
    this.catalogue = catalogue;
    this.jdbc = jdbc;
  }

  List<Candidate> build(UUID projectId) {
    return evaluate(catalogue.concepts(), symbols(projectId));
  }

  /** Pure evaluation (unit-tested). */
  static List<Candidate> evaluate(List<Concept> concepts, List<SymbolInfo> symbols) {
    List<Candidate> out = new ArrayList<>();
    int ref = 1;
    for (Concept c : concepts) {
      List<SymbolInfo> matched = symbols.stream().filter(s -> matches(c.match(), s)).toList();
      if (matched.isEmpty()) continue;
      List<SymbolInfo> pool = matched;
      if (!c.anchorKinds().isEmpty()) {
        Set<UUID> files = new java.util.HashSet<>();
        matched.forEach(s -> files.add(s.fileId()));
        pool =
            symbols.stream()
                .filter(s -> files.contains(s.fileId()) && c.anchorKinds().contains(s.kind()))
                .filter(s -> !s.synthetic() || s.kind().equals("MODULE"))
                .toList();
        if (pool.isEmpty()) pool = matched;
      } else {
        pool = matched.stream().filter(s -> !s.synthetic() || s.kind().equals("MODULE")).toList();
      }
      List<SymbolInfo> ranked =
          pool.stream()
              .sorted(
                  Comparator.comparingInt(SymbolInfo::fanIn)
                      .reversed()
                      .thenComparingInt(SymbolInfo::loc)
                      .thenComparingInt(s -> s.name().length())
                      .thenComparing(SymbolInfo::path)
                      .thenComparingInt(SymbolInfo::startLine))
              .toList();
      Map<UUID, SymbolInfo> unique = new LinkedHashMap<>();
      for (SymbolInfo s : ranked) {
        if (unique.size() >= MAX_ANCHORS) break;
        unique.putIfAbsent(s.id(), s);
      }
      List<Anchor> anchors = new ArrayList<>();
      for (SymbolInfo s : unique.values()) {
        anchors.add(
            new Anchor(
                "A" + ref++,
                s.fileId(),
                s.path(),
                s.id(),
                s.qualifiedName(),
                s.signature(),
                s.startLine(),
                s.endLine()));
      }
      out.add(
          new Candidate(
              c.key(),
              c.label(),
              c.key(),
              c.difficulty(),
              c.technology(),
              c.prerequisites(),
              matched.size(),
              anchors));
    }
    return out;
  }

  static boolean matches(Match m, SymbolInfo s) {
    if (!m.language().isEmpty() && (s.language() == null || !m.language().contains(s.language())))
      return false;
    return any(m.role(), s.roles())
        || any(m.annotation(), s.annotations())
        || any(m.relation(), s.outgoingKinds())
        || any(m.hook(), s.hooks())
        || m.kind().contains(s.kind())
        || any(m.modifier(), s.modifiers())
        || any(m.routeFramework(), s.routeFrameworks())
        || (s.fileRole() != null && m.fileRole().contains(s.fileRole()))
        || (s.declaredType() != null && m.declaredType().contains(s.declaredType()))
        || (s.signature() != null
            && m.signature().stream()
                .anyMatch(r -> Pattern.compile(r).matcher(s.signature()).find()));
  }

  private static boolean any(List<String> wanted, List<String> present) {
    for (String w : wanted) if (present.contains(w)) return true;
    return false;
  }

  List<SymbolInfo> symbols(UUID projectId) {
    return jdbc.sql(
            """
            SELECT s.id, s.file_id, f.path, f.language, f.role AS file_role, s.kind, s.name, s.qualified_name, s.signature,
                   s.start_line, s.end_line, s.roles, ARRAY(SELECT jsonb_array_elements(s.annotations)->>'name') AS ann, s.modifiers,
                   s.declared_type, coalesce(s.loc, s.end_line - s.start_line + 1) AS loc, s.synthetic,
                   (SELECT count(*) FROM symbol_relation r WHERE r.to_symbol_id = s.id AND r.confidence IN ('EXACT', 'NAME_MATCH')
                      AND r.kind <> 'ANNOTATED_WITH') AS fan_in,
                   ARRAY(SELECT DISTINCT r.kind FROM symbol_relation r WHERE r.from_symbol_id = s.id) AS out_kinds,
                   ARRAY(SELECT DISTINCT regexp_replace(coalesce(t.name, r.to_external, ''), '^.*[#.]', '') FROM symbol_relation r
                           LEFT JOIN symbol t ON t.id = r.to_symbol_id WHERE r.from_symbol_id = s.id AND r.kind = 'USES_HOOK') AS hooks,
                   ARRAY(SELECT DISTINCT framework FROM route WHERE handler_symbol_id = s.id) AS frameworks
            FROM symbol s JOIN project_file f ON f.id = s.file_id
            WHERE s.project_id = :p AND f.sensitive_reason IS NULL AND f.ignore_reason IS NULL
            ORDER BY f.path, s.start_line, s.qualified_name
            """)
        .param("p", projectId)
        .query((rs, n) ->
            new SymbolInfo(
                rs.getObject("id", UUID.class),
                rs.getObject("file_id", UUID.class),
                rs.getString("path"),
                rs.getString("language"),
                rs.getString("file_role"),
                rs.getString("kind"),
                rs.getString("name"),
                rs.getString("qualified_name"),
                rs.getString("signature"),
                rs.getInt("start_line"),
                rs.getInt("end_line"),
                strings(rs.getArray("roles")),
                strings(rs.getArray("ann")),
                strings(rs.getArray("modifiers")),
                rs.getString("declared_type"),
                rs.getInt("loc"),
                rs.getInt("fan_in"),
                strings(rs.getArray("out_kinds")),
                strings(rs.getArray("hooks")),
                strings(rs.getArray("frameworks")),
                rs.getBoolean("synthetic")))
        .list();
  }

  private static List<String> strings(@Nullable Array a) throws SQLException {
    return a == null ? List.of() : List.of((String[]) a.getArray());
  }
}
