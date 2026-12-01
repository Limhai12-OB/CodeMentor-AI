package com.codementor.ai.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.codementor.ai.AiGateway;
import com.codementor.ai.EmbeddingModelChanged;
import com.codementor.ai.GenerationRequest;
import com.codementor.ai.GenerationRequest.ChatMessage;
import com.codementor.ai.StructuredOutput;
import com.codementor.ai.TaskType;
import com.codementor.shared.ApiException;
import com.codementor.shared.ErrorCode;
import com.codementor.support.AbstractIntegrationTest;
import com.codementor.support.FakeOllama;
import com.codementor.support.FakeOllama.ChatScript;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The AI module end to end — HTTP API, database, gateway — against a fake Ollama speaking the
 * documented API (FR-131–FR-142, AC-131–AC-142; API_CONTRACTS.md §10).
 */
class AiIT extends AbstractIntegrationTest {

  static final FakeOllama OLLAMA = new FakeOllama();

  static {
    DefaultAiGateway.RETRY_DELAY_MS = 50;
  }

  @DynamicPropertySource
  static void ollama(DynamicPropertyRegistry registry) {
    registry.add("codementor.ai.default-ollama-url", OLLAMA::url);
  }

  record TestAnswer(String answer, double confidence) {}

  private final JsonMapper json = JsonMapper.builder().build();
  @Autowired AiGateway gateway;
  @Autowired JdbcClient jdbc;

  /** Collects published events (they're published on the request thread, not the test thread). */
  @TestConfiguration
  static class EventCapture {
    static final List<EmbeddingModelChanged> EVENTS = new CopyOnWriteArrayList<>();

    @EventListener
    void on(EmbeddingModelChanged e) {
      EVENTS.add(e);
    }
  }

  @BeforeEach
  void resetState() throws Exception {
    OLLAMA.resetModels();
    var reset = send("POST", "/api/v1/ai/settings/reset", "{\"confirm\":true}", Map.of());
    assertThat(reset.statusCode()).as(reset.body()).isEqualTo(200);
    jdbc.sql("DELETE FROM ai_generation_log").update();
    EventCapture.EVENTS.clear();
  }

  // ----------------------------------------------------------------- status & discovery

  @Test
  void statusIsReadyWhenEveryAssignedModelIsInstalled() throws Exception {
    assertThat(body(get("/api/v1/ai/settings")).path("status").path("state").asString())
        .isEqualTo("READY");
    JsonNode status = body(get("/api/v1/ai/status"));
    assertThat(status.path("state").asString()).isEqualTo("READY");
    assertThat(status.path("ollamaVersion").asString()).isEqualTo("0.40.11");
    assertThat(status.path("isLoopback").asBoolean()).isTrue();
    assertThat(status.path("missingModels")).isEmpty();
  }

  @Test
  void statusIsDegradedWhenAModelIsMissingAndUnavailableWhenOllamaIsDown() throws Exception {
    OLLAMA.remove("qwen2.5:7b");
    send("POST", "/api/v1/ai/models/refresh", "", Map.of());
    JsonNode degraded = body(get("/api/v1/ai/status"));
    assertThat(degraded.path("state").asString()).isEqualTo("DEGRADED");
    assertThat(degraded.path("missingModels").findValuesAsString("model")).contains("qwen2.5:7b");

    OLLAMA.setDown(true);
    send("POST", "/api/v1/ai/models/refresh", "", Map.of()); // invalidates the cached status
    JsonNode down = body(get("/api/v1/ai/status"));
    assertThat(down.path("state").asString()).isEqualTo("UNAVAILABLE");
    assertThat(down.path("ollamaReachable").asBoolean()).isFalse();
    // generation fails fast with a clear, retryable error instead of hanging
    assertThatThrownBy(() -> gateway.generate(chat(TaskType.QUICK_TASK)))
        .isInstanceOfSatisfying(
            ApiException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.AI_UNAVAILABLE));
  }

  @Test
  void modelsReportCapabilitiesThinkingVerifiedDimensionAndMemoryEstimate() throws Exception {
    JsonNode models = body(send("POST", "/api/v1/ai/models/refresh", "", Map.of()));
    JsonNode qwen3 = find(models, "name", "qwen3:4b");
    assertThat(qwen3.path("thinking").asString()).isEqualTo("ALWAYS");
    assertThat(qwen3.path("estimatedResidentBytesAtDefaultCtx").asLong())
        .isGreaterThan(2_497_293_918L);
    // G8: quiz generation moved to gemma3:4b; qwen3:4b is now only a fallback.
    assertThat(find(models, "name", "gemma3:4b").path("assignedTo").toString())
        .contains("QUIZ_GENERATION");
    JsonNode bge = find(models, "name", "bge-m3:latest");
    assertThat(bge.path("embeddingDim").asInt()).isEqualTo(1024); // probed with a real /api/embed
    assertThat(find(models, "name", "llama3.2:3b").path("thinking").asString()).isEqualTo("NONE");
    assertThat(qwen3.path("embeddingDim").isNull())
        .isTrue(); // hidden size isn't a vector dimension
  }

  // ----------------------------------------------------------------- connection (FR-131, FR-140)

  @Test
  void connectionValidatesAddressesAndRequiresConfirmationForRemoteHosts() throws Exception {
    HttpResponse<String> current = get("/api/v1/ai/connection");
    String etag = current.headers().firstValue("ETag").orElseThrow();

    assertThat(
            code(
                send(
                    "PUT",
                    "/api/v1/ai/connection",
                    "{\"baseUrl\":\"http://u:p@localhost:1\"}",
                    Map.of())))
        .isEqualTo("OLLAMA_URL_INVALID");
    HttpResponse<String> remote =
        send(
            "PUT",
            "/api/v1/ai/connection",
            "{\"baseUrl\":\"http://192.168.1.20:11434\"}",
            Map.of());
    assertThat(remote.statusCode()).isEqualTo(409);
    assertThat(code(remote)).isEqualTo("CONFIRMATION_REQUIRED");

    HttpResponse<String> confirmed =
        send(
            "PUT",
            "/api/v1/ai/connection",
            "{\"baseUrl\":\"http://192.168.1.20:11434\",\"confirmNonLoopback\":true}",
            Map.of("If-Match", etag));
    assertThat(confirmed.statusCode()).as(confirmed.body()).isEqualTo(200);
    assertThat(body(confirmed).path("warnings").findValuesAsString("code"))
        .contains("NON_LOOPBACK_URL");
    assertThat(body(confirmed).path("settings").path("isLoopback").asBoolean()).isFalse();

    // the privacy facts follow the setting (FR-140)
    JsonNode info = body(get("/api/v1/system/info"));
    assertThat(info.path("networkDestinations").get(0).path("host").asString())
        .isEqualTo("192.168.1.20:11434");
    assertThat(info.path("networkDestinations").get(0).path("local").asBoolean()).isFalse();

    // stale version → 412
    HttpResponse<String> stale =
        send(
            "PUT",
            "/api/v1/ai/connection",
            "{\"baseUrl\":\"" + OLLAMA.url() + "\"}",
            Map.of("If-Match", etag));
    assertThat(stale.statusCode()).isEqualTo(412);
    assertThat(code(stale)).isEqualTo("SETTINGS_VERSION_CONFLICT");
  }

  @Test
  void connectionTestDoesNotSave() throws Exception {
    JsonNode ok =
        body(
            send(
                "POST",
                "/api/v1/ai/connection/test",
                "{\"baseUrl\":\"" + OLLAMA.url() + "\"}",
                Map.of()));
    assertThat(ok.path("reachable").asBoolean()).isTrue();
    assertThat(ok.path("version").asString()).isEqualTo("0.40.11");
    JsonNode bad =
        body(
            send(
                "POST",
                "/api/v1/ai/connection/test",
                "{\"baseUrl\":\"http://127.0.0.1:1\"}",
                Map.of()));
    assertThat(bad.path("reachable").asBoolean()).isFalse();
    assertThat(bad.path("error").path("code").asString()).isEqualTo("AI_UNAVAILABLE");
    assertThat(body(get("/api/v1/ai/connection")).path("baseUrl").asString())
        .isEqualTo(OLLAMA.url());
  }

  // ----------------------------------------------------------------- routing (FR-133)

  @Test
  void routingOnlyAcceptsInstalledCompatibleModels() throws Exception {
    JsonNode routing = body(get("/api/v1/ai/routing"));
    assertThat(routing.path("routes")).hasSize(TaskType.values().length);
    assertThat(find(routing.path("routes"), "taskType", "EXPLANATION").path("status").asString())
        .isEqualTo("OK");

    assertThat(
            code(
                send(
                    "PUT",
                    "/api/v1/ai/routing/EXPLANATION",
                    "{\"model\":\"mistral:7b\"}",
                    Map.of())))
        .isEqualTo("MODEL_NOT_INSTALLED");
    assertThat(
            code(
                send(
                    "PUT",
                    "/api/v1/ai/routing/EXPLANATION",
                    "{\"model\":\"bge-m3:latest\"}",
                    Map.of())))
        .isEqualTo("MODEL_INCOMPATIBLE");
    assertThat(
            code(send("PUT", "/api/v1/ai/routing/EMBEDDING", "{\"model\":\"qwen3:4b\"}", Map.of())))
        .isEqualTo("MODEL_INCOMPATIBLE");
    HttpResponse<String> embeddingFallback =
        send(
            "PUT",
            "/api/v1/ai/routing/EMBEDDING",
            "{\"model\":\"bge-m3:latest\",\"fallbackModel\":\"bge-m3:latest\"}",
            Map.of());
    assertThat(code(embeddingFallback)).isEqualTo("VALIDATION_FAILED");

    HttpResponse<String> ok =
        send(
            "PUT",
            "/api/v1/ai/routing/EXPLANATION",
            "{\"model\":\"gemma3:4b\",\"fallbackModel\":\"llama3.2:3b\",\"temperature\":0.2,\"numCtx\":8192,\"numPredict\":900}",
            Map.of());
    assertThat(ok.statusCode()).as(ok.body()).isEqualTo(200);
    JsonNode explanation = body(ok).path("route");
    assertThat(explanation.path("model").asString()).isEqualTo("gemma3:4b");
    assertThat(explanation.path("temperature").asDouble()).isEqualTo(0.2);

    // the fallback is reported when the primary disappears
    OLLAMA.remove("gemma3:4b");
    send("POST", "/api/v1/ai/models/refresh", "", Map.of());
    assertThat(
            find(body(get("/api/v1/ai/routing")).path("routes"), "taskType", "EXPLANATION")
                .path("status")
                .asString())
        .isEqualTo("FALLBACK");
  }

  @Test
  void changingTheEmbeddingModelRequiresReindexing() throws Exception {
    OLLAMA.add(
        new FakeOllama.Model(
            "nomic-embed-text:latest",
            "sha256:nomic",
            274_000_000L,
            "nomic-bert",
            List.of("embedding"),
            null,
            Map.of("general.architecture", "nomic-bert")));
    OLLAMA.setEmbeddingDim(768);
    send("POST", "/api/v1/ai/models/refresh", "", Map.of());
    HttpResponse<String> response =
        send(
            "PUT",
            "/api/v1/ai/routing/EMBEDDING",
            "{\"model\":\"nomic-embed-text:latest\"}",
            Map.of());
    assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
    assertThat(body(response).path("warnings").findValuesAsString("code"))
        .contains("REINDEX_REQUIRED");
    JsonNode route = body(response).path("route");
    assertThat(route.path("embeddingDim").asInt()).isEqualTo(768); // measured, not assumed
    assertThat(EventCapture.EVENTS)
        .containsExactly(
            new EmbeddingModelChanged("bge-m3:latest", "nomic-embed-text:latest", 768));
  }

  // ----------------------------------------------------------------- runtime (FR-137, FR-138)

  @Test
  void runtimeSettingsAreValidatedAndVersioned() throws Exception {
    HttpResponse<String> current = get("/api/v1/ai/runtime");
    String etag = current.headers().firstValue("ETag").orElseThrow();
    String valid =
        "{\"memoryMode\":\"LOW_MEMORY\",\"keepAlive\":\"1m\",\"memoryCeilingBytes\":6442450944,"
            + "\"maxConcurrentGenerations\":2,\"thinkingAllowanceTokens\":600,\"warmOnOpen\":false,"
            + "\"prefetchNextLesson\":false,\"showThinking\":true,\"coachNotesEnabled\":true}";
    HttpResponse<String> ok = send("PUT", "/api/v1/ai/runtime", valid, Map.of("If-Match", etag));
    assertThat(ok.statusCode()).as(ok.body()).isEqualTo(200);
    assertThat(body(ok).path("settings").path("memoryMode").asString()).isEqualTo("LOW_MEMORY");
    assertThat(body(ok).path("warnings").findValuesAsString("code")).contains("HIGH_CONCURRENCY");
    // a 1 GiB ceiling is below every assigned model's estimate
    String tiny = valid.replace("6442450944", "1073741824");
    HttpResponse<String> low = send("PUT", "/api/v1/ai/runtime", tiny, Map.of());
    assertThat(body(low).path("warnings").findValuesAsString("code"))
        .contains("MEMORY_CEILING_EXCEEDED");
    assertThat(send("PUT", "/api/v1/ai/runtime", valid, Map.of("If-Match", etag)).statusCode())
        .isEqualTo(412);
    assertThat(
            code(
                send(
                    "PUT", "/api/v1/ai/runtime", valid.replace("\"1m\"", "\"forever\""), Map.of())))
        .isEqualTo("VALIDATION_FAILED");
    assertThat(
            code(
                send(
                    "PUT",
                    "/api/v1/ai/runtime",
                    valid.replace(
                        "\"maxConcurrentGenerations\":2", "\"maxConcurrentGenerations\":9"),
                    Map.of())))
        .isEqualTo("VALIDATION_FAILED");
  }

  @Test
  void resetNeedsConfirmationAndMutationsNeedTheClientHeader() throws Exception {
    assertThat(code(send("POST", "/api/v1/ai/settings/reset", "{\"confirm\":false}", Map.of())))
        .isEqualTo("CONFIRMATION_REQUIRED");
    HttpRequest noHeader =
        HttpRequest.newBuilder(url("/api/v1/ai/settings/reset"))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString("{\"confirm\":true}"))
            .build();
    assertThat(http.send(noHeader, HttpResponse.BodyHandlers.ofString()).statusCode())
        .isEqualTo(403);
  }

  // ----------------------------------------------------------------- health check (FR-135)

  /** No default routes to qwen3:4b since G8; tests of always-thinking behaviour opt in. */
  private void routeQuizzesToQwen3() {
    try {
      HttpResponse<String> r =
          send(
              "PUT",
              "/api/v1/ai/routing/QUIZ_GENERATION",
              "{\"model\":\"qwen3:4b\",\"fallbackModel\":\"qwen2.5:7b\",\"temperature\":0.5,\"numCtx\":8192,\"numPredict\":2500}",
              Map.of());
      assertThat(r.statusCode()).as(r.body()).isEqualTo(200);
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  @Test
  void healthCheckProbesEachModelOnceAndLeavesNothingLoaded() throws Exception {
    routeQuizzesToQwen3();
    JsonNode report = body(send("POST", "/api/v1/ai/health-check", "{}", Map.of()));
    assertThat(report.path("ollama").path("reachable").asBoolean()).isTrue();
    assertThat(report.path("tasks")).hasSize(TaskType.values().length);
    report
        .path("tasks")
        .forEach(t -> assertThat(t.path("probe").path("ok").asBoolean()).as(t.toString()).isTrue());
    // qwen3:4b always reasons → warning, not failure
    assertThat(report.path("overall").asString()).isEqualTo("WARN");
    assertThat(
            find(report.path("tasks"), "task", "EMBEDDING")
                .path("probe")
                .path("embeddingDim")
                .asInt())
        .isEqualTo(1024);
    // 4 distinct generation models (qwen3:4b, qwen2.5:7b, gemma3:4b for lessons since G5,
    // llama3.2:3b) probed once each, not once per task, then unloaded
    assertThat(OLLAMA.requests("/api/chat")).hasSize(4);
    assertThat(OLLAMA.loaded()).isEmpty();
  }

  @Test
  void healthCheckReportsMissingModelsWithInstallCommand() throws Exception {
    OLLAMA.remove("llama3.2:3b");
    JsonNode report =
        body(send("POST", "/api/v1/ai/health-check", "{\"tasks\":[\"QUICK_TASK\"]}", Map.of()));
    JsonNode quick = report.path("tasks").get(0);
    assertThat(quick.path("installed").asBoolean()).isFalse();
    assertThat(quick.path("hint").asString()).isEqualTo("ollama pull llama3.2:3b");
    assertThat(quick.path("warnings").toString()).contains("fallback qwen3:4b");
    assertThat(report.path("overall").asString()).isEqualTo("FAIL");
  }

  // ----------------------------------------------------------------- gateway (FR-134, FR-137,
  // FR-139)

  @Test
  void generationStreamsAndLogsMetadataOnly() {
    // A task routed to the always-thinking qwen3:4b (no default uses it as primary since G8).
    routeQuizzesToQwen3();
    OLLAMA.enqueueChat(ChatScript.ok("thinking...", "Hello there"));
    var result = gateway.generate(chat(TaskType.QUIZ_GENERATION));
    assertThat(result.content()).isEqualTo("Hello there");
    assertThat(result.thinking()).isEqualTo("thinking...");
    assertThat(result.model()).isEqualTo("qwen3:4b");
    assertThat(result.fallbackUsed()).isFalse();
    assertThat(result.stats().outputTokens()).isEqualTo(10);
    JsonNode sent = OLLAMA.requests("/api/chat").getLast();
    assertThat(sent.has("think")).isFalse(); // qwen3:4b always thinks; think:false would be ignored
    assertThat(sent.path("options").path("num_predict").asInt()).isEqualTo(2500 + 1024);

    var row =
        jdbc.sql("SELECT task_type, model, outcome, output_tokens FROM ai_generation_log")
            .query()
            .singleRow();
    assertThat(row)
        .containsEntry("task_type", "QUIZ_GENERATION")
        .containsEntry("outcome", "OK")
        .containsEntry("output_tokens", 10);
    // no prompt or response text is stored anywhere in the log table
    String all =
        jdbc.sql("SELECT row_to_json(l)::text FROM ai_generation_log l")
            .query(String.class)
            .single();
    assertThat(all).doesNotContain("Hello there").doesNotContain("Explain");
  }

  @Test
  void fallbackModelIsUsedAndDisclosedWhenThePrimaryIsMissing() {
    OLLAMA.remove("gemma3:4b");
    var result = gateway.generate(chat(TaskType.EXPLANATION));
    assertThat(result.model()).isEqualTo("llama3.2:3b");
    assertThat(result.fallbackUsed()).isTrue();
    OLLAMA.remove("llama3.2:3b");
    assertThatThrownBy(() -> gateway.generate(chat(TaskType.EXPLANATION)))
        .isInstanceOfSatisfying(
            ApiException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.MODEL_NOT_INSTALLED));
  }

  @Test
  void balancedModeUnloadsThePreviousGenerationModel() {
    gateway.generate(chat(TaskType.QUICK_TASK)); // llama3.2:3b
    assertThat(OLLAMA.loaded()).containsExactly("llama3.2:3b");
    gateway.generate(chat(TaskType.EXPLANATION)); // gemma3:4b (G6)
    assertThat(OLLAMA.loaded()).containsExactly("gemma3:4b");
  }

  @Test
  void modelsLoadedByOtherToolsAreNeverUnloaded() {
    // A model no task routes to, so this app can never have loaded it itself (whatever ran before).
    OLLAMA.add(
        FakeOllama.llm("phi4-mini:latest", "phi3", 2_491_876_774L, null, 32, 8, 128, 131072));
    OLLAMA.markLoaded("phi4-mini:latest"); // e.g. the user is chatting with it in another app
    gateway.generate(chat(TaskType.QUICK_TASK));
    assertThat(OLLAMA.loaded()).contains("phi4-mini:latest", "llama3.2:3b");
  }

  @Test
  void structuredOutputIsRepairedOnceThenRejected() {
    OLLAMA.enqueueChat(
        ChatScript.ok(null, "{\"answer\":\"\"}"),
        ChatScript.ok(null, "{\"answer\":\"42\",\"confidence\":0.8}"));
    var repaired =
        gateway.generateStructured(
            chat(TaskType.ANSWER_EVALUATION),
            new StructuredOutput<>("test-answer", TestAnswer.class));
    assertThat(repaired.repaired()).isTrue();
    assertThat(repaired.value()).isEqualTo(new TestAnswer("42", 0.8));
    JsonNode repairCall = OLLAMA.requests("/api/chat").getLast();
    assertThat(repairCall.path("format").path("required").toString()).contains("answer");
    assertThat(repairCall.path("messages").toString())
        .contains("did not match the required JSON schema");

    OLLAMA.enqueueChat(ChatScript.ok(null, "not json"), ChatScript.ok(null, "still not json"));
    assertThatThrownBy(() ->
            gateway.generateStructured(
                chat(TaskType.ANSWER_EVALUATION),
                new StructuredOutput<>("test-answer", TestAnswer.class)))
        .isInstanceOfSatisfying(
            ApiException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.INVALID_OUTPUT));
    assertThat(
            jdbc.sql("SELECT outcome FROM ai_generation_log ORDER BY created_at")
                .query(String.class)
                .list())
        .containsExactly("REPAIRED", "INVALID_OUTPUT");
  }

  @Test
  void reasoningThatExhaustsTheBudgetFailsFastWithoutRepair() {
    // as measured for qwen3:4b: only thinking, then done_reason=length with empty content
    OLLAMA.enqueueChat(
        new ChatScript(
            List.of(
                "{\"message\":{\"role\":\"assistant\",\"thinking\":\"Let me think...\"},\"done\":false}",
                "{\"message\":{\"role\":\"assistant\",\"content\":\"\"},\"done\":true,"
                    + "\"done_reason\":\"length\",\"eval_count\":1424}"),
            0,
            200,
            null));
    assertThatThrownBy(() ->
            gateway.generateStructured(
                chat(TaskType.QUIZ_GENERATION),
                new StructuredOutput<>("test-answer", TestAnswer.class)))
        .isInstanceOfSatisfying(
            ApiException.class,
            e -> {
              assertThat(e.code()).isEqualTo(ErrorCode.INVALID_OUTPUT);
              assertThat(e.getMessage()).contains("whole output budget on reasoning");
            });
    assertThat(OLLAMA.requests("/api/chat")).hasSize(1); // no repair call
  }

  @Test
  void ollamaErrorsBecomeClearMessages() {
    String oom = "{\"error\":\"model requires more system memory (9.1 GiB)\"}";
    OLLAMA.enqueueChat(ChatScript.httpError(500, oom), ChatScript.httpError(500, oom));
    assertThatThrownBy(() -> gateway.generate(chat(TaskType.QUICK_TASK)))
        .isInstanceOfSatisfying(
            ApiException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.MODEL_LOAD_FAILED));
    assertThat(jdbc.sql("SELECT outcome FROM ai_generation_log").query(String.class).single())
        .isEqualTo("ERROR");
  }

  @Test
  void busyOllamaIsRetriedOnce() {
    OLLAMA.enqueueChat(
        ChatScript.httpError(503, "{\"error\":\"server busy, please try again\"}"),
        ChatScript.ok(null, "after retry"));
    assertThat(gateway.generate(chat(TaskType.QUICK_TASK)).content()).isEqualTo("after retry");
    assertThat(OLLAMA.requests("/api/chat")).hasSize(2);
  }

  @Test
  void runningGenerationsCanBeCancelledOverHttp() throws Exception {
    OLLAMA.enqueueChat(
        ChatScript.ok(null, "a long answer that keeps streaming for a while").slow(100));
    var id = new java.util.concurrent.CompletableFuture<String>();
    var result =
        java.util.concurrent.CompletableFuture.supplyAsync(() ->
            gateway.stream(
                chat(TaskType.EXPLANATION),
                new com.codementor.ai.StreamListener() {
                  @Override
                  public void onStart(String generationId, String model, boolean fallback) {
                    id.complete(generationId);
                  }

                  @Override
                  public void onContent(String delta) {}
                }));
    String generationId = id.get(5, java.util.concurrent.TimeUnit.SECONDS);
    Thread.sleep(250);
    assertThat(
            send("POST", "/api/v1/generations/" + generationId + "/cancel", "", Map.of())
                .statusCode())
        .isEqualTo(202);
    var cancelled = result.get(5, java.util.concurrent.TimeUnit.SECONDS);
    assertThat(cancelled.stopped()).isTrue();
    assertThat(cancelled.content()).isNotEqualTo("a long answer that keeps streaming for a while");
    assertThat(code(send("POST", "/api/v1/generations/" + generationId + "/cancel", "", Map.of())))
        .isEqualTo("GENERATION_NOT_FOUND");
    assertThat(jdbc.sql("SELECT outcome FROM ai_generation_log").query(String.class).single())
        .isEqualTo("CANCELLED");
  }

  @Test
  void embeddingsUseTheRoutedModel() throws Exception {
    var vectors = gateway.embed(List.of("class A {}", "class B {}"));
    assertThat(vectors).hasSize(2).allSatisfy(v -> assertThat(v).hasSize(1024));
    assertThat(OLLAMA.requests("/api/embed").getLast().path("model").asString())
        .isEqualTo("bge-m3:latest");
  }

  @Test
  void loadedModelsCanBeUnloaded() throws Exception {
    OLLAMA.markLoaded("qwen3:4b");
    JsonNode loaded = body(get("/api/v1/ai/models/loaded"));
    assertThat(loaded.findValuesAsString("name")).containsExactly("qwen3:4b");
    assertThat(send("POST", "/api/v1/ai/models/qwen3:4b/unload", "", Map.of()).statusCode())
        .isEqualTo(204);
    assertThat(OLLAMA.loaded()).isEmpty();
    assertThat(code(send("POST", "/api/v1/ai/models/qwen3:4b/unload", "", Map.of())))
        .isEqualTo("MODEL_NOT_FOUND");
  }

  // ----------------------------------------------------------------- helpers

  private static GenerationRequest chat(TaskType task) {
    return GenerationRequest.ofMessages(
        task, List.of(new ChatMessage("user", "Explain this class.")), true);
  }

  private HttpResponse<String> send(
      String method, String path, String body, Map<String, String> headers) throws Exception {
    HttpRequest.Builder b =
        HttpRequest.newBuilder(url(path))
            .header("X-CodeMentor-Client", "web")
            .header("Content-Type", "application/json")
            .method(
                method,
                body.isEmpty()
                    ? HttpRequest.BodyPublishers.noBody()
                    : HttpRequest.BodyPublishers.ofString(body));
    headers.forEach(b::header);
    return http.send(b.build(), HttpResponse.BodyHandlers.ofString());
  }

  private JsonNode body(HttpResponse<String> response) {
    assertThat(response.statusCode()).as(response.body()).isLessThan(300);
    return json.readTree(response.body());
  }

  private String code(HttpResponse<String> response) {
    assertThat(response.statusCode()).as(response.body()).isGreaterThanOrEqualTo(400);
    return json.readTree(response.body()).path("code").asString();
  }

  private static JsonNode find(JsonNode array, String field, String value) {
    for (JsonNode n : array) {
      if (n.path(field).asString().equals(value)) {
        return n;
      }
    }
    throw new AssertionError("No element with " + field + "=" + value + " in " + array);
  }
}
