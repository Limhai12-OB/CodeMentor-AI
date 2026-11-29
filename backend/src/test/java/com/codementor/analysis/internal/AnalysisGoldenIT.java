package com.codementor.analysis.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.codementor.support.AbstractFixtureIT;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Golden-file tests of the whole analysis on each fixture project (TESTING_STRATEGY.md §3, §5; PRD
 * AC-INT-01…-04, -08): spring-petshop (Java/Spring), express-todo (CommonJS/ESM, Express),
 * next-blog (App Router, tsconfig aliases), nest-shop (decorator routes, DI) and mixed-monorepo
 * (Spring + React TS + pnpm workspace). Facts are rendered as sorted text so diffs are reviewable.
 * Regenerate with {@code -Dgolden.update=true} and review every change.
 */
class AnalysisGoldenIT extends AbstractFixtureIT {

  static final Path GOLDENS = Path.of("src/test/resources/goldens");
  static final List<String> FACTS =
      List.of(
          "symbols",
          "relations",
          "technologies",
          "entrypoints",
          "routes",
          "dependencies",
          "modules",
          "diagnostics");

  @Autowired JdbcClient jdbc;

  @ParameterizedTest
  @ValueSource(
      strings = {"spring-petshop", "express-todo", "next-blog", "nest-shop", "mixed-monorepo"})
  void fixtureMatchesTheGoldenFilesAndIsDeterministic(String fixture) throws Exception {
    byte[] archive = zipFixture(fixture);
    UUID first = importAndAwait(archive);
    long cacheRows =
        jdbc.sql("SELECT count(*) FROM file_analysis_cache").query(Long.class).single();
    UUID second = importAndAwait(archive);

    for (String name : FACTS) {
      String actual = render(name, first);
      assertThat(render(name, second))
          .as("determinism of " + fixture + " " + name + " (AC-INT-08)")
          .isEqualTo(actual);
      Path golden = GOLDENS.resolve(fixture).resolve(name + ".txt");
      if (Boolean.getBoolean("golden.update")) {
        Files.createDirectories(golden.getParent());
        Files.writeString(golden, actual);
      }
      assertThat(actual)
          .as("golden " + golden + " (AC-INT-01)")
          .isEqualTo(Files.readString(golden));
    }
    // The second import reused every cached analysis (same content, same analyzer version).
    assertThat(jdbc.sql("SELECT count(*) FROM file_analysis_cache").query(Long.class).single())
        .isEqualTo(cacheRows);
  }

  // ------------------------------------------------------------------ rendering

  private String render(String name, UUID p) {
    List<String> lines =
        switch (name) {
          case "symbols" ->
              jdbc.sql(
                      """
                      SELECT s.kind, s.qualified_name, s.start_line, s.end_line, array_to_string(s.roles, ',') AS roles,
                             s.synthetic, f.path
                      FROM symbol s JOIN project_file f ON f.id = s.file_id WHERE s.project_id = :p
                      """)
                  .param("p", p)
                  .query((rs, n) ->
                      rs.getString("kind")
                          + " "
                          + rs.getString("qualified_name")
                          + " @"
                          + rs.getInt("start_line")
                          + "-"
                          + rs.getInt("end_line")
                          + (rs.getString("roles").isEmpty()
                              ? ""
                              : " [" + rs.getString("roles") + "]")
                          + (rs.getBoolean("synthetic") ? " synthetic" : ""))
                  .list();
          case "relations" ->
              jdbc.sql(
                      """
                      SELECT a.qualified_name AS from_qn, r.kind, r.confidence, b.qualified_name AS to_qn, r.to_external,
                             (SELECT string_agg(c2.qualified_name, '|' ORDER BY c2.qualified_name) FROM symbol_relation_candidate c
                                JOIN symbol c2 ON c2.id = c.symbol_id WHERE c.relation_id = r.id) AS candidates,
                             r.source_line
                      FROM symbol_relation r JOIN symbol a ON a.id = r.from_symbol_id LEFT JOIN symbol b ON b.id = r.to_symbol_id
                      WHERE r.project_id = :p AND r.kind <> 'ANNOTATED_WITH'
                      """)
                  .param("p", p)
                  .query((rs, n) ->
                      rs.getString("from_qn")
                          + " "
                          + rs.getString("kind")
                          + " "
                          + rs.getString("confidence")
                          + " -> "
                          + (rs.getString("to_qn") != null
                              ? rs.getString("to_qn")
                              : rs.getString("candidates") != null
                                  ? "one of {" + rs.getString("candidates") + "}"
                                  : "external " + rs.getString("to_external"))
                          + " :"
                          + rs.getObject("source_line"))
                  .list();
          case "technologies" ->
              jdbc.sql(
                      """
                      SELECT t.name, t.category, t.version, t.confidence,
                             (SELECT string_agg(f.path || ':' || coalesce(e.line::text, '-'), ', ' ORDER BY f.path, e.line)
                                FROM technology_evidence e JOIN project_file f ON f.id = e.file_id WHERE e.technology_id = t.id) AS evidence
                      FROM technology t WHERE t.project_id = :p
                      """)
                  .param("p", p)
                  .query((rs, n) ->
                      rs.getString("name")
                          + " "
                          + rs.getString("category")
                          + " "
                          + rs.getString("version")
                          + " "
                          + rs.getString("confidence")
                          + " evidence="
                          + rs.getString("evidence"))
                  .list();
          case "entrypoints" ->
              jdbc.sql(
                      "SELECT e.kind, f.path, s.qualified_name FROM entry_point e JOIN project_file f ON f.id = e.file_id"
                          + " LEFT JOIN symbol s ON s.id = e.symbol_id WHERE e.project_id = :p")
                  .param("p", p)
                  .query((rs, n) -> rs.getString(1) + " " + rs.getString(2) + " " + rs.getString(3))
                  .list();
          case "routes" ->
              jdbc.sql(
                      "SELECT r.http_method, r.path, s.qualified_name FROM route r LEFT JOIN symbol s ON s.id = r.handler_symbol_id"
                          + " WHERE r.project_id = :p")
                  .param("p", p)
                  .query(
                      (rs, n) -> rs.getString(1) + " " + rs.getString(2) + " -> " + rs.getString(3))
                  .list();
          case "dependencies" ->
              jdbc.sql(
                      "SELECT a.path, d.kind, d.resolution, d.raw_specifier, b.path FROM file_dependency d"
                          + " JOIN project_file a ON a.id = d.from_file_id LEFT JOIN project_file b ON b.id = d.to_file_id"
                          + " WHERE d.project_id = :p")
                  .param("p", p)
                  .query((rs, n) ->
                      rs.getString(1)
                          + " "
                          + rs.getString(2)
                          + " "
                          + rs.getString(3)
                          + " "
                          + rs.getString(4)
                          + (rs.getString(5) == null ? "" : " -> " + rs.getString(5)))
                  .list();
          case "modules" -> {
            List<String> nodes =
                jdbc.sql(
                        "SELECT module_key, label, layer, file_count, fan_in, fan_out FROM module_node WHERE project_id = :p")
                    .param("p", p)
                    .query((rs, n) ->
                        "node "
                            + rs.getString(1)
                            + " ("
                            + rs.getString(2)
                            + ") "
                            + rs.getString(3)
                            + " files="
                            + rs.getInt(4)
                            + " in="
                            + rs.getInt(5)
                            + " out="
                            + rs.getInt(6))
                    .list();
            List<String> edges =
                jdbc.sql(
                        "SELECT a.module_key, b.module_key, e.weight FROM module_edge e JOIN module_node a ON a.id = e.from_module_id"
                            + " JOIN module_node b ON b.id = e.to_module_id WHERE e.project_id = :p")
                    .param("p", p)
                    .query((rs, n) ->
                        "edge " + rs.getString(1) + " -> " + rs.getString(2) + " x" + rs.getInt(3))
                    .list();
            yield Stream.concat(nodes.stream(), edges.stream()).toList();
          }
          case "diagnostics" ->
              jdbc.sql(
                      "SELECT d.stage, d.severity, d.code, f.path, d.line FROM processing_diagnostic d"
                          + " LEFT JOIN project_file f ON f.id = d.file_id WHERE d.project_id = :p")
                  .param("p", p)
                  .query((rs, n) ->
                      rs.getString(1)
                          + " "
                          + rs.getString(2)
                          + " "
                          + rs.getString(3)
                          + " "
                          + rs.getString(4)
                          + ":"
                          + rs.getObject(5))
                  .list();
          default -> throw new IllegalArgumentException(name);
        };
    return lines.stream().sorted().collect(Collectors.joining("\n", "", "\n"));
  }
}
