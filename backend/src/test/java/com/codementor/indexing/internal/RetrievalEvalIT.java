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
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * Retrieval regression suite, stub mode (TESTING_STRATEGY.md §8; P4-21): deterministic bag-of-words
 * embeddings + the real FTS, fusion and filters. Guards tokenisation, ranking and fusion against
 * regressions; the thresholds are the first baseline (2026-11-29) and must not drop. Absolute
 * quality is measured in live mode ({@code RetrievalLiveAiIT}).
 */
class RetrievalEvalIT extends AbstractFixtureIT {

  static final FakeOllama OLLAMA = new FakeOllama();
  static final String BASE = "spring-petshop/src/main/java/com/acme/petshop/";

  /** Baseline of the stub run (recall@10, MRR) per mode; a drop fails the build. */
  static final Map<String, double[]> BASELINE =
      Map.of(
          "KEYWORD", new double[] {0.95, 0.73},
          "SEMANTIC", new double[] {0.90, 0.68},
          "HYBRID", new double[] {0.93, 0.77});

  @AfterAll
  static void stop() {
    OLLAMA.close();
  }

  @Test
  void stubRetrievalMeetsTheBaseline() throws Exception {
    HttpResponse<String> put =
        send("PUT", "/api/v1/ai/connection", "{\"baseUrl\":\"" + OLLAMA.url() + "\"}", Map.of());
    assertThat(put.statusCode()).as(put.body()).isEqualTo(200);
    UUID project = importAndAwait(zipFixture("spring-petshop"));
    awaitEmbedded(this, project);

    List<Query> queries = RetrievalEvaluation.load("/retrieval/spring-petshop-queries.yaml", BASE);
    assertThat(queries).hasSize(30);
    Map<String, Metrics> results = new LinkedHashMap<>();
    for (String mode : List.of("KEYWORD", "SEMANTIC", "HYBRID")) {
      results.put(
          mode, RetrievalEvaluation.evaluate(queries, q -> searchPaths(this, project, q, mode)));
    }
    String report =
        RetrievalEvaluation.report("Retrieval — stub embeddings (spring-petshop)", results);
    RetrievalEvaluation.write(Path.of("target/retrieval/stub.md"), report);
    System.out.println(report);
    results.forEach((mode, m) -> {
      assertThat(m.recallAt10())
          .as(mode + " recall@10\n" + report)
          .isGreaterThanOrEqualTo(BASELINE.get(mode)[0]);
      assertThat(m.mrr())
          .as(mode + " MRR\n" + report)
          .isGreaterThanOrEqualTo(BASELINE.get(mode)[1]);
    });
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
