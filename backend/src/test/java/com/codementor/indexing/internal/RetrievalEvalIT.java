package com.codementor.indexing.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.codementor.support.AbstractFixtureIT;
import com.codementor.support.FakeOllama;
import com.codementor.support.RetrievalEvaluation;
import com.codementor.support.RetrievalEvaluation.Metrics;
import com.codementor.support.RetrievalEvaluation.Query;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;

/**
 * Retrieval regression suite, stub mode (TESTING_STRATEGY.md §8; P4-21): deterministic bag-of-words
 * embeddings + the real FTS, fusion and filters. Guards tokenisation, ranking and fusion against
 * regressions; the thresholds are the first baseline (2026-11-29) and must not drop. Absolute
 * quality is measured in live mode ({@code RetrievalLiveAiIT}).
 */
class RetrievalEvalIT extends AbstractFixtureIT {

  static final FakeOllama OLLAMA = new FakeOllama();

  /** Query-set base path per fixture (relevant paths in the YAML are relative to it). */
  static final Map<String, String> BASES =
      Map.of(
          "spring-petshop", "spring-petshop/src/main/java/com/acme/petshop/",
          "next-blog", "next-blog/",
          "express-todo", "express-todo/");

  /**
   * Baselines of the stub run (recall@10, MRR) per fixture and mode; a drop fails the build. Set
   * from the first run (spring-petshop 2026-11-29, JS/TS fixtures 2026-11-30).
   */
  static final Map<String, Map<String, double[]>> BASELINE =
      Map.of(
          "spring-petshop",
          Map.of(
              "KEYWORD", new double[] {0.95, 0.73},
              "SEMANTIC", new double[] {0.90, 0.68},
              "HYBRID", new double[] {0.93, 0.77}),
          "next-blog",
          Map.of(
              "KEYWORD", new double[] {0.93, 0.84},
              "SEMANTIC", new double[] {0.93, 0.84},
              "HYBRID", new double[] {0.93, 0.87}),
          "express-todo",
          Map.of(
              "KEYWORD", new double[] {1.0, 0.86},
              "SEMANTIC", new double[] {0.95, 0.90},
              "HYBRID", new double[] {1.0, 0.87}));

  @AfterAll
  static void stop() {
    OLLAMA.close();
  }

  @ParameterizedTest
  @ValueSource(strings = {"spring-petshop", "next-blog", "express-todo"})
  void stubRetrievalMeetsTheBaseline(String fixture) throws Exception {
    HttpResponse<String> put =
        send("PUT", "/api/v1/ai/connection", "{\"baseUrl\":\"" + OLLAMA.url() + "\"}", Map.of());
    assertThat(put.statusCode()).as(put.body()).isEqualTo(200);
    Map<String, Metrics> results = evaluate(this, fixture);
    String report =
        RetrievalEvaluation.report("Retrieval — stub embeddings (" + fixture + ")", results);
    RetrievalEvaluation.write(Path.of("target/retrieval/stub-" + fixture + ".md"), report);
    System.out.println(report);
    results.forEach((mode, m) -> {
      double[] base = BASELINE.get(fixture).get(mode);
      assertThat(m.recallAt10())
          .as(fixture + " " + mode + " recall@10\n" + report)
          .isGreaterThanOrEqualTo(base[0]);
      assertThat(m.mrr())
          .as(fixture + " " + mode + " MRR\n" + report)
          .isGreaterThanOrEqualTo(base[1]);
    });
  }

  /** Imports the fixture, waits for embeddings, runs its query set in all three modes. */
  static Map<String, Metrics> evaluate(AbstractFixtureIT it, String fixture) throws Exception {
    UUID project = it.importFixture(fixture);
    awaitEmbedded(it, project);
    List<Query> queries =
        RetrievalEvaluation.load("/retrieval/" + fixture + "-queries.yaml", BASES.get(fixture));
    Map<String, Metrics> results = new LinkedHashMap<>();
    for (String mode : List.of("KEYWORD", "SEMANTIC", "HYBRID")) {
      results.put(
          mode, RetrievalEvaluation.evaluate(queries, q -> searchPaths(it, project, q, mode)));
    }
    return results;
  }

  static List<String> searchPaths(AbstractFixtureIT it, UUID project, String query, String mode)
      throws Exception {
    String body = "{\"query\":" + it.jsonString(query) + ",\"mode\":\"" + mode + "\",\"size\":20}";
    HttpResponse<String> r =
        it.send("POST", "/api/v1/projects/" + project + "/search", body, Map.of());
    assertThat(r.statusCode()).as(r.body()).isEqualTo(200);
    JsonNode response = it.json.readTree(r.body());
    if (!mode.equals("KEYWORD")) {
      assertThat(response.path("effectiveMode").asString())
          .as("semantic must be available")
          .isEqualTo(mode);
    }
    List<String> paths = new ArrayList<>();
    response.path("items").forEach(i -> paths.add(i.path("path").asString()));
    return paths;
  }

  static void awaitEmbedded(AbstractFixtureIT it, UUID project) throws Exception {
    long deadline = System.currentTimeMillis() + 600_000;
    JsonNode s = null;
    while (System.currentTimeMillis() < deadline) {
      s = it.getJson("/api/v1/projects/" + project + "/analysis/status");
      if (s.path("index").path("state").asString().equals("READY") && s.path("activeJob").isNull())
        return;
      if (s.path("activeJob").isNull()
          && !s.path("index").path("state").asString().equals("READY")) {
        throw new AssertionError("embedding did not complete: " + s);
      }
      Thread.sleep(250);
    }
    throw new AssertionError("index not ready: " + s);
  }
}
