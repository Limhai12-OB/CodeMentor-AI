package com.codementor.indexing.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.codementor.support.AbstractFixtureIT;
import com.codementor.support.RetrievalEvaluation;
import com.codementor.support.RetrievalEvaluation.Metrics;
import com.codementor.support.RetrievalEvaluation.Query;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Retrieval evaluation with the real embedding model (AI_EVALUATION.md §4, TESTING_STRATEGY.md §8;
 * P4-21, AC-INT-06). Skipped unless run with {@code -Dlive-ai=true}; needs Ollama on {@code
 * localhost:11434} (or {@code -Dollama.url}) with {@code bge-m3:latest}. Writes {@code
 * target/retrieval/live.md}. Target: HYBRID recall@10 ≥ 0.80.
 *
 * <p>Ablations: {@code -Deval.min-similarity=0.3}, {@code -Deval.weight-symbol=2}.
 */
@EnabledIfSystemProperty(named = "live-ai", matches = "true")
class RetrievalLiveAiIT extends AbstractFixtureIT {

  static final String URL = System.getProperty("ollama.url", "http://localhost:11434");
  static final String BASE = "spring-petshop/src/main/java/com/acme/petshop/";

  @DynamicPropertySource
  static void live(DynamicPropertyRegistry registry) {
    registry.add(
        "codementor.indexing.semantic-min-similarity",
        () -> System.getProperty("eval.min-similarity", "0.40"));
    registry.add(
        "codementor.indexing.weight-symbol", () -> System.getProperty("eval.weight-symbol", "1.5"));
  }

  @Test
  void liveRetrievalMeetsTheTarget() throws Exception {
    HttpResponse<String> put =
        send("PUT", "/api/v1/ai/connection", "{\"baseUrl\":\"" + URL + "\"}", Map.of());
    assertThat(put.statusCode()).as(put.body()).isEqualTo(200);
    UUID project = importAndAwait(zipFixture("spring-petshop"));
    long started = System.nanoTime();
    RetrievalEvalIT.awaitEmbedded(this, project);
    double embedSeconds = (System.nanoTime() - started) / 1e9;
    var status = getJson("/api/v1/projects/" + project + "/analysis/status").path("index");

    List<Query> queries = RetrievalEvaluation.load("/retrieval/spring-petshop-queries.yaml", BASE);
    Map<String, Metrics> results = new LinkedHashMap<>();
    long[] latency = new long[1];
    for (String mode : List.of("KEYWORD", "SEMANTIC", "HYBRID")) {
      results.put(
          mode,
          RetrievalEvaluation.evaluate(
              queries,
              q -> {
                long t = System.nanoTime();
                List<String> paths = RetrievalEvalIT.searchPaths(this, project, q, mode);
                if (mode.equals("HYBRID")) latency[0] += System.nanoTime() - t;
                return paths;
              }));
    }
    String report =
        RetrievalEvaluation.report(
                "Retrieval — live "
                    + status.path("embeddingModel").asString()
                    + " (spring-petshop)",
                results)
            + String.format(
                java.util.Locale.ROOT,
                "%nRun %s · Ollama %s · %d chunks embedded in %.1f s · HYBRID mean latency %.0f ms (incl. query embedding) · similarity floor %s · w_symbol %s%n",
                Instant.now(),
                URL,
                status.path("chunksTotal").asLong(),
                embedSeconds,
                latency[0] / 1e6 / queries.size(),
                System.getProperty("eval.min-similarity", "0.40"),
                System.getProperty("eval.weight-symbol", "1.5"));
    RetrievalEvaluation.write(Path.of("target/retrieval/live.md"), report);
    System.out.println(report);
    assertThat(results.get("HYBRID").recallAt10())
        .as("AC-INT-06 HYBRID recall@10\n" + report)
        .isGreaterThanOrEqualTo(0.80);
  }
}
