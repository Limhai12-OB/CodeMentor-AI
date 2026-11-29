package com.codementor.indexing.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.codementor.support.AbstractFixtureIT;
import com.codementor.support.RetrievalEvaluation;
import com.codementor.support.RetrievalEvaluation.Metrics;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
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

  @DynamicPropertySource
  static void live(DynamicPropertyRegistry registry) {
    registry.add(
        "codementor.indexing.semantic-min-similarity",
        () -> System.getProperty("eval.min-similarity", "0.40"));
    registry.add(
        "codementor.indexing.weight-symbol", () -> System.getProperty("eval.weight-symbol", "1.5"));
  }

  @ParameterizedTest
  @ValueSource(strings = {"spring-petshop", "next-blog", "express-todo"})
  void liveRetrievalMeetsTheTarget(String fixture) throws Exception {
    HttpResponse<String> put =
        send("PUT", "/api/v1/ai/connection", "{\"baseUrl\":\"" + URL + "\"}", Map.of());
    assertThat(put.statusCode()).as(put.body()).isEqualTo(200);
    long started = System.nanoTime();
    Map<String, Metrics> results = RetrievalEvalIT.evaluate(this, fixture);
    double seconds = (System.nanoTime() - started) / 1e9;
    String report =
        RetrievalEvaluation.report("Retrieval — live bge-m3 (" + fixture + ")", results)
            + String.format(
                java.util.Locale.ROOT,
                "%nRun %s · Ollama %s · import + embedding + 3 modes in %.1f s · similarity floor %s · w_symbol %s%n",
                Instant.now(),
                URL,
                seconds,
                System.getProperty("eval.min-similarity", "0.40"),
                System.getProperty("eval.weight-symbol", "1.5"));
    RetrievalEvaluation.write(Path.of("target/retrieval/live-" + fixture + ".md"), report);
    System.out.println(report);
    assertThat(results.get("HYBRID").recallAt10())
        .as("AC-INT-06 HYBRID recall@10\n" + report)
        .isGreaterThanOrEqualTo(0.80);
  }
}
