package com.codementor.ai.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.codementor.ai.internal.OllamaApi.ChatCall;
import com.codementor.ai.internal.OllamaApi.Message;
import com.codementor.ai.internal.OllamaClient.CallTimeouts;
import com.codementor.ai.internal.OllamaClient.CancelToken;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Verifies the Ollama behaviour MODEL_ROUTING.md marks [Verify M2] against a REAL Ollama (P2-14).
 * Skipped unless run with {@code -Dlive-ai=true} (needs Ollama on localhost:11434 with the default
 * models). Observations are written to {@code target/live-ai/observations.json} and summarised in
 * docs/MODEL_EVALUATION.md.
 */
@EnabledIfSystemProperty(named = "live-ai", matches = "true")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class OllamaLiveAiIT {

  static final String URL = System.getProperty("ollama.url", "http://localhost:11434");
  static final JsonMapper JSON = JsonMapper.builder().build();
  static final Map<String, Object> OBSERVATIONS = new LinkedHashMap<>();
  static OllamaClient client;
  static final HttpClient RAW = HttpClient.newHttpClient();

  @BeforeAll
  static void start() {
    var t =
        new AiProperties.Timeouts(
            Duration.ofSeconds(2),
            Duration.ofSeconds(5),
            Duration.ofSeconds(10),
            Duration.ofSeconds(120),
            Duration.ofSeconds(180),
            Duration.ofSeconds(60),
            Duration.ofSeconds(300),
            Duration.ofSeconds(60));
    client = new OllamaClient(JSON, new AiProperties(URL, t));
    OBSERVATIONS.put("ollamaVersion", client.version());
  }

  @AfterAll
  static void writeObservations() throws Exception {
    for (var m : client.ps()) {
      client.unload(m.name());
    }
    client.destroy();
    Path out = Path.of("target/live-ai/observations.json");
    Files.createDirectories(out.getParent());
    Files.writeString(out, JSON.writerWithDefaultPrettyPrinter().writeValueAsString(OBSERVATIONS));
  }

  private static HttpResponse<String> raw(String path, String body) throws Exception {
    return RAW.send(
        HttpRequest.newBuilder(URI.create(URL + path))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(body))
            .build(),
        HttpResponse.BodyHandlers.ofString());
  }

  @Test
  @Order(1)
  void errorBodiesAreJsonWithAnErrorField() throws Exception {
    HttpResponse<String> show = raw("/api/show", "{\"model\":\"no-such-model:1b\"}");
    HttpResponse<String> chat =
        raw(
            "/api/chat",
            "{\"model\":\"no-such-model:1b\",\"messages\":[{\"role\":\"user\",\"content\":\"hi\"}]}");
    OBSERVATIONS.put("errorShow", Map.of("status", show.statusCode(), "body", show.body()));
    OBSERVATIONS.put("errorChat", Map.of("status", chat.statusCode(), "body", chat.body()));
    assertThat(show.statusCode()).isEqualTo(404);
    assertThat(chat.statusCode()).isEqualTo(404);
    assertThat(JSON.readTree(show.body()).path("error").isString()).isTrue();
    assertThat(JSON.readTree(chat.body()).path("error").isString()).isTrue();
    // and the client surfaces it as a 404 with Ollama's message
    assertThatThrownBy(() -> client.show("no-such-model:1b"))
        .isInstanceOfSatisfying(
            OllamaCallException.class,
            e -> {
              assertThat(e.status()).isEqualTo(404);
              assertThat(e.getMessage()).contains("not found");
            });
    assertThat(
            AiErrors.map(
                    new OllamaCallException(OllamaCallException.Kind.HTTP_ERROR, 404, "x", null))
                .code()
                .name())
        .isEqualTo("MODEL_NOT_INSTALLED");
  }

  @Test
  @Order(2)
  void qwen3AlwaysThinksAndThinkFalseLeaksReasoningIntoContent() {
    var show = client.show("qwen3:4b");
    OBSERVATIONS.put("qwen3ThinkingValues", show.thinkingValues().toString());
    Map<String, Object> results = new LinkedHashMap<>();
    Map<Boolean, OllamaApi.ChatOutcome> outcomes = new LinkedHashMap<>();
    for (Boolean think : new Boolean[] {null, Boolean.FALSE}) {
      var outcome =
          client.chat(
              new ChatCall(
                  "qwen3:4b",
                  List.of(new Message("user", "What is 2+2? Answer with one number.")),
                  null,
                  Map.of("num_predict", 600, "num_ctx", 2048, "temperature", 0),
                  think,
                  "5m"),
              new CallTimeouts(
                  Duration.ofSeconds(180), Duration.ofSeconds(60), Duration.ofSeconds(300)),
              noop(),
              new CancelToken());
      outcomes.put(think, outcome);
      results.put(
          "think=" + think,
          Map.of(
              "thinkingChars", outcome.thinking().length(),
              "contentChars", outcome.content().length(),
              "evalCount", String.valueOf(outcome.stats().evalCount()),
              "doneReason", String.valueOf(outcome.doneReason()),
              "firstTokenMs", String.valueOf(outcome.firstTokenMs()),
              "firstContentMs", String.valueOf(outcome.firstContentMs())));
    }
    OBSERVATIONS.put("qwen3Thinking", results);
    var omitted = outcomes.get(null);
    var disabled = outcomes.get(Boolean.FALSE);
    // think omitted: reasoning arrives separately in message.thinking; the answer is clean
    assertThat(omitted.thinking()).isNotEmpty();
    assertThat(omitted.content().strip()).isEqualTo("4");
    // think:false: the model still reasons (similar token count) but the reasoning is emitted as
    // untagged content, so it can't be separated from the answer. Hence the router never sends
    // think:false to an ALWAYS-thinking model (MODEL_ROUTING.md §4.1).
    assertThat(disabled.thinking()).isEmpty();
    assertThat(disabled.content().length()).isGreaterThan(50);
    assertThat(disabled.stats().evalCount()).isGreaterThan(omitted.stats().evalCount() / 2);
  }

  @Test
  @Order(3)
  void disconnectStopsGenerationSoTheModelIsFreeAgain() throws Exception {
    String model = "llama3.2:3b";
    CallTimeouts t =
        new CallTimeouts(Duration.ofSeconds(180), Duration.ofSeconds(60), Duration.ofSeconds(300));
    // warm up and measure a baseline short request
    client.chat(shortCall(model), t, noop(), new CancelToken());
    long baselineStart = System.nanoTime();
    var baseline = client.chat(shortCall(model), t, noop(), new CancelToken());
    long baselineMs = (System.nanoTime() - baselineStart) / 1_000_000;

    // start a long generation and cancel it after a few tokens
    CancelToken token = new CancelToken();
    AtomicInteger tokens = new AtomicInteger();
    var longCall =
        new ChatCall(
            model,
            List.of(new Message("user", "Write a very long story about a lighthouse keeper.")),
            null,
            Map.of("num_predict", 1500, "num_ctx", 2048),
            null,
            "5m");
    var future =
        CompletableFuture.supplyAsync(() ->
            client.chat(
                longCall,
                t,
                new OllamaClient.StreamSink() {
                  @Override
                  public void thinking(String delta) {}

                  @Override
                  public void content(String delta) {
                    tokens.incrementAndGet();
                  }
                },
                token));
    long deadline = System.nanoTime() + Duration.ofSeconds(60).toNanos();
    while (tokens.get() < 10 && System.nanoTime() < deadline) {
      Thread.sleep(20);
    }
    token.cancel();
    var cancelled = future.get();
    assertThat(cancelled.cancelled()).isTrue();

    // immediately send the next request to the same model: if Ollama kept generating the
    // abandoned 1500 tokens, this would wait behind it (tens of seconds)
    long nextStart = System.nanoTime();
    var next = client.chat(shortCall(model), t, noop(), new CancelToken());
    long nextMs = (System.nanoTime() - nextStart) / 1_000_000;
    OBSERVATIONS.put(
        "disconnect",
        Map.of(
            "model",
            model,
            "baselineShortRequestMs",
            baselineMs,
            "tokensBeforeCancel",
            tokens.get(),
            "nextShortRequestMs",
            nextMs,
            "nextFirstTokenMs",
            String.valueOf(next.firstTokenMs()),
            "baselineFirstTokenMs",
            String.valueOf(baseline.firstTokenMs())));
    // Within 2 s of the baseline means the abandoned generation did not block the model.
    assertThat(nextMs).isLessThan(baselineMs + 2000);
    client.unload(model);
  }

  @Test
  @Order(4)
  void bgeM3Returns1024DimensionalNormalisedVectors() {
    var response =
        client.embed("bge-m3:latest", List.of("public class Hello {}", "def main(): pass"), "0");
    float[] v = response.embeddings().getFirst();
    double norm = 0;
    for (float x : v) {
      norm += x * x;
    }
    OBSERVATIONS.put("bgeM3", Map.of("dim", v.length, "l2norm", Math.sqrt(norm)));
    assertThat(v).hasSize(1024);
    assertThat(Math.sqrt(norm)).isBetween(0.99, 1.01);
  }

  @Test
  @Order(5)
  void streamedChunksCarryTheDocumentedFields() throws Exception {
    HttpResponse<String> response =
        raw(
            "/api/chat",
            "{\"model\":\"llama3.2:3b\",\"stream\":true,\"options\":{\"num_predict\":5},"
                + "\"messages\":[{\"role\":\"user\",\"content\":\"Say hi\"}]}");
    String[] lines = response.body().strip().split("\n");
    JsonNode last = JSON.readTree(lines[lines.length - 1]);
    OBSERVATIONS.put("finalChunkFields", JSON.writeValueAsString(last.propertyNames()));
    assertThat(last.path("done").asBoolean()).isTrue();
    for (String f :
        List.of(
            "done_reason",
            "total_duration",
            "load_duration",
            "prompt_eval_count",
            "eval_count",
            "eval_duration")) {
      assertThat(last.has(f)).as(f).isTrue();
    }
    client.unload("llama3.2:3b");
  }

  private static ChatCall shortCall(String model) {
    return new ChatCall(
        model,
        List.of(new Message("user", "Say OK.")),
        null,
        Map.of("num_predict", 8, "num_ctx", 2048),
        null,
        "5m");
  }

  static OllamaClient.StreamSink noop() {
    return new OllamaClient.StreamSink() {
      @Override
      public void thinking(String delta) {}

      @Override
      public void content(String delta) {}
    };
  }
}
