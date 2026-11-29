package com.codementor.ai.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.codementor.ai.internal.OllamaApi.ChatCall;
import com.codementor.ai.internal.OllamaApi.ChatOutcome;
import com.codementor.ai.internal.OllamaApi.Message;
import com.codementor.ai.internal.OllamaClient.CallTimeouts;
import com.codementor.ai.internal.OllamaClient.CancelToken;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import tools.jackson.databind.json.JsonMapper;

/**
 * Model evaluation run #1, performance part (DS-PERF; AI_EVALUATION.md §7, P2-14). Measures per
 * installed completion model: cold load, warm time to first token / first answer token, output
 * speed, total time, thinking overhead, resident memory at num_ctx 8192, and JSON-schema validity
 * of a structured task. Each prompt runs 3× and medians are reported. Quality metrics need the
 * datasets that arrive with later phases (DS-EXP, DS-LES, DS-QZ) and are not part of run #1.
 *
 * <p>Skipped unless {@code -Dlive-ai=true}. Writes {@code target/live-ai/model-evaluation.json}.
 */
@EnabledIfSystemProperty(named = "live-ai", matches = "true")
class ModelEvaluationLiveAiIT {

  static final String URL = System.getProperty("ollama.url", "http://localhost:11434");
  static final List<String> MODELS = List.of("llama3.2:3b", "gemma3:4b", "qwen3:4b", "qwen2.5:7b");
  static final int RUNS = 3;
  static final int NUM_CTX = 8192;
  static final JsonMapper JSON = JsonMapper.builder().build();

  static final String CODE =
      """
      @RestController
      @RequestMapping("/api/orders")
      public class OrderController {
        private final OrderService orders;
        public OrderController(OrderService orders) { this.orders = orders; }

        @PostMapping
        public ResponseEntity<OrderDto> create(@Valid @RequestBody CreateOrderRequest request) {
          Order order = orders.place(request.customerId(), request.items());
          return ResponseEntity.created(URI.create("/api/orders/" + order.id())).body(OrderDto.from(order));
        }

        @GetMapping("/{id}")
        public OrderDto get(@PathVariable UUID id) {
          return orders.find(id).map(OrderDto::from).orElseThrow(() -> new OrderNotFound(id));
        }
      }
      """;

  static final String EXPLAIN =
      "Explain to a beginner what this Spring controller does, step by step, in at most 150 words:\n\n"
          + CODE;

  static final String QUIZ =
      "Write one multiple-choice question that checks whether a beginner understands what happens when"
          + " POST /api/orders is called in this code. Respond with JSON only.\n\n"
          + CODE;

  @Test
  void measureModels() throws Exception {
    var t =
        new AiProperties.Timeouts(
            Duration.ofSeconds(2),
            Duration.ofSeconds(5),
            Duration.ofSeconds(10),
            Duration.ofSeconds(120),
            Duration.ofSeconds(240),
            Duration.ofSeconds(90),
            Duration.ofSeconds(400),
            Duration.ofSeconds(60));
    OllamaClient client = new OllamaClient(JSON, new AiProperties(URL, t));
    StructuredOutputRunner structured = new StructuredOutputRunner(JSON);
    CallTimeouts timeouts =
        new CallTimeouts(Duration.ofSeconds(240), Duration.ofSeconds(90), Duration.ofSeconds(400));
    Map<String, Object> report = new LinkedHashMap<>();
    report.put("ollamaVersion", client.version());
    report.put("numCtx", NUM_CTX);
    report.put("runs", RUNS);
    Map<String, Object> perModel = new LinkedHashMap<>();
    try {
      for (var m : client.ps()) {
        client.unload(m.name());
      }
      for (String model : MODELS) {
        Map<String, Object> r = new LinkedHashMap<>();
        // cold: nothing loaded
        ChatOutcome cold =
            client.chat(
                call(model, EXPLAIN, null), timeouts, OllamaLiveAiIT.noop(), new CancelToken());
        r.put("coldLoadMs", ms(cold.stats().loadNs()));
        r.put("coldFirstTokenMs", cold.firstTokenMs());
        var ps = client.ps().stream().filter(p -> p.name().equals(model)).findFirst().orElseThrow();
        r.put("residentBytes", ps.size());
        r.put("residentVramBytes", ps.sizeVram());
        r.put("cpuOffload", ps.sizeVram() < ps.size());

        List<Long> ttft = new ArrayList<>();
        List<Long> firstContent = new ArrayList<>();
        List<Long> total = new ArrayList<>();
        List<Double> tps = new ArrayList<>();
        List<Long> outTokens = new ArrayList<>();
        List<Long> thinkingChars = new ArrayList<>();
        for (int i = 0; i < RUNS; i++) {
          ChatOutcome o =
              client.chat(
                  call(model, EXPLAIN, null), timeouts, OllamaLiveAiIT.noop(), new CancelToken());
          ttft.add(o.firstTokenMs());
          firstContent.add(o.firstContentMs() == null ? o.wallMs() : o.firstContentMs());
          total.add(o.wallMs());
          tps.add(o.stats().tokensPerSecond());
          outTokens.add((long) o.stats().evalCount());
          thinkingChars.add((long) o.thinking().length());
        }
        r.put("warmFirstTokenMsP50", median(ttft));
        r.put("warmFirstAnswerTokenMsP50", median(firstContent));
        r.put("explanationTotalMsP50", median(total));
        r.put("tokensPerSecondP50", Math.round(medianD(tps) * 10) / 10.0);
        r.put("explanationOutputTokensP50", median(outTokens));
        r.put("thinkingCharsP50", median(thinkingChars));

        int valid = 0;
        List<Long> jsonTotal = new ArrayList<>();
        List<String> problems = new ArrayList<>();
        var schema = structured.schemaNode("eval-quiz");
        for (int i = 0; i < RUNS; i++) {
          ChatOutcome o =
              client.chat(
                  call(model, QUIZ, schema), timeouts, OllamaLiveAiIT.noop(), new CancelToken());
          jsonTotal.add(o.wallMs());
          var check = structured.check("eval-quiz", o.content());
          if (check.valid()) {
            valid++;
          } else {
            problems.addAll(check.errors());
          }
        }
        r.put("jsonValidFirstTry", valid + "/" + RUNS);
        r.put("jsonTotalMsP50", median(jsonTotal));
        r.put("jsonProblems", problems.stream().distinct().limit(5).toList());
        perModel.put(model, r);
        client.unload(model);
      }
      report.put("models", perModel);

      // embeddings throughput: 32 chunks of ~250 tokens, 3 batches
      List<String> chunks = new ArrayList<>();
      for (int i = 0; i < 32; i++) {
        chunks.add("// chunk " + i + "\n" + CODE);
      }
      client.embed("bge-m3:latest", List.of("warm up"), "5m");
      List<Long> batchMs = new ArrayList<>();
      for (int i = 0; i < RUNS; i++) {
        long start = System.nanoTime();
        client.embed("bge-m3:latest", chunks, "5m");
        batchMs.add((System.nanoTime() - start) / 1_000_000);
      }
      var bge =
          client.ps().stream()
              .filter(p -> p.name().equals("bge-m3:latest"))
              .findFirst()
              .orElseThrow();
      report.put(
          "embedding",
          Map.of(
              "model",
              "bge-m3:latest",
              "batchSize",
              32,
              "batchMsP50",
              median(batchMs),
              "chunksPerSecond",
              Math.round(32_000.0 / median(batchMs) * 10) / 10.0,
              "residentBytes",
              bge.size()));
      client.unload("bge-m3:latest");
    } finally {
      client.destroy();
    }
    Path out = Path.of("target/live-ai/model-evaluation.json");
    Files.createDirectories(out.getParent());
    Files.writeString(out, JSON.writerWithDefaultPrettyPrinter().writeValueAsString(report));
    assertThat(perModel).hasSize(MODELS.size());
  }

  private static ChatCall call(
      String model, String prompt, tools.jackson.databind.JsonNode format) {
    Map<String, Object> options = new LinkedHashMap<>();
    options.put("num_ctx", NUM_CTX);
    // answer budget + thinking allowance for always-thinking models (MODEL_ROUTING.md §4.1)
    options.put("num_predict", model.startsWith("qwen3") ? 400 + 1024 : 400);
    options.put("temperature", format == null ? 0.3 : 0.0);
    options.put("seed", 42);
    return new ChatCall(model, List.of(new Message("user", prompt)), format, options, null, "5m");
  }

  private static Long ms(Long ns) {
    return ns == null ? null : ns / 1_000_000;
  }

  private static long median(List<Long> values) {
    List<Long> sorted = new ArrayList<>(values);
    Collections.sort(sorted);
    return sorted.get(sorted.size() / 2);
  }

  private static double medianD(List<Double> values) {
    List<Double> sorted = new ArrayList<>(values);
    Collections.sort(sorted);
    return sorted.get(sorted.size() / 2);
  }
}
