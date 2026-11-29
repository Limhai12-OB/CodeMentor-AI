package com.codementor.ai.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.codementor.ai.TaskType;
import com.codementor.ai.internal.AiSettings.Route;
import com.codementor.shared.ApiException;
import com.codementor.shared.ErrorCode;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** Pure unit tests of the AI module's rules (FR-131–FR-142, MODEL_ROUTING.md). */
class AiUnitTest {

  // ------------------------------------------------------------- URL rules (FR-131, SEC §11)

  @Test
  void urlRulesAcceptHostAndPortOnly() {
    assertThat(UrlRules.validate(" http://localhost:11434/ ")).isEqualTo("http://localhost:11434");
    assertThat(UrlRules.validate("https://gpu-box.lan:8443")).isEqualTo("https://gpu-box.lan:8443");
    for (String bad :
        List.of(
            "localhost:11434",
            "ftp://localhost:11434",
            "http://user:pw@localhost:11434",
            "http://localhost:11434/api",
            "http://localhost:11434?x=1",
            "http://localhost:11434#f",
            "http://localhost:99999",
            "javascript:alert(1)",
            "")) {
      assertThatThrownBy(() -> UrlRules.validate(bad))
          .as(bad)
          .isInstanceOfSatisfying(
              ApiException.class,
              e -> assertThat(e.code()).isEqualTo(ErrorCode.OLLAMA_URL_INVALID));
    }
  }

  @Test
  void localMeansThisComputer() {
    assertThat(UrlRules.isLocal("http://localhost:11434")).isTrue();
    assertThat(UrlRules.isLocal("http://127.0.0.1:11434")).isTrue();
    assertThat(UrlRules.isLocal("http://127.4.5.6:11434")).isTrue();
    assertThat(UrlRules.isLocal("http://[::1]:11434")).isTrue();
    assertThat(UrlRules.isLocal("http://host.docker.internal:11434")).isTrue();
    assertThat(UrlRules.isLocal("http://192.168.1.20:11434")).isFalse();
    assertThat(UrlRules.isLocal("http://localhost.evil.com:11434")).isFalse();
    assertThat(UrlRules.isLocal("http://127.0.0.1.nip.io:11434")).isFalse();
  }

  // ------------------------------------------------------------- model profiles (FR-133)

  private static ModelProfile profile(String name, List<String> caps, List<Object> thinking) {
    return new ModelProfile(
        name,
        "d",
        "qwen3",
        "4B",
        "Q4_K_M",
        2_500_000_000L,
        caps,
        40960,
        2560,
        null,
        thinking,
        36,
        8,
        128,
        true);
  }

  @Test
  void thinkingModeIsReadFromShowValues() {
    assertThat(profile("a", List.of("completion", "thinking"), List.of(true)).thinking())
        .isEqualTo(ModelProfile.Thinking.ALWAYS);
    assertThat(profile("b", List.of("completion", "thinking"), List.of(true, false)).thinking())
        .isEqualTo(ModelProfile.Thinking.OPTIONAL);
    assertThat(profile("c", List.of("completion"), null).thinking())
        .isEqualTo(ModelProfile.Thinking.NONE);
    assertThat(profile("d", List.of("completion", "thinking"), List.of("high", "low")).thinking())
        .isEqualTo(ModelProfile.Thinking.ALWAYS);
  }

  @Test
  void memoryEstimateUsesKvCacheArithmetic() {
    ModelProfile p = profile("qwen3:4b", List.of("completion"), null);
    // 2 (K,V) × 36 layers × 8 KV heads × 128 dims × 2 bytes (f16) = 147,456 bytes per token
    assertThat(p.kvBytesPerToken()).isEqualTo(147_456L);
    assertThat(p.estimatedResidentBytes(8192))
        .isEqualTo(2_500_000_000L + 147_456L * 8192 + ModelProfile.OVERHEAD_BYTES);
    ModelProfile unknown =
        new ModelProfile(
            "x",
            "d",
            "f",
            "",
            "",
            1,
            List.of("completion"),
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            true);
    assertThat(unknown.estimatedResidentBytes(8192)).isNull();
  }

  @Test
  void intOfTakesMaxOfPerLayerArrays() {
    var json = JsonMapper.builder().build();
    assertThat(ModelCatalog.intOf(json.readTree("[4, 8, 2]"))).isEqualTo(8);
    assertThat(ModelCatalog.intOf(json.readTree("12"))).isEqualTo(12);
    assertThat(ModelCatalog.intOf(json.readTree("\"x\""))).isNull();
    assertThat(ModelCatalog.intOf(null)).isNull();
  }

  // ------------------------------------------------------------- router (FR-133, FR-134)

  private static Route route(TaskType t, Boolean think) {
    return new Route(t, "m", null, new BigDecimal("0.30"), 8192, 1200, 7, think, null);
  }

  @Test
  void alwaysThinkingModelGetsNoThinkFlagButAThinkingAllowance() {
    var s =
        ModelRouter.resolve(
            TaskType.EXPLANATION,
            route(TaskType.EXPLANATION, false),
            "qwen3:4b",
            false,
            profile("qwen3:4b", List.of("completion", "thinking"), List.of(true)),
            800);
    assertThat(s.think()).isNull(); // think:false would have no effect on qwen3:4b
    assertThat(s.thinkingExpected()).isTrue();
    assertThat(s.options())
        .containsEntry("num_predict", 2000)
        .containsEntry("num_ctx", 8192)
        .containsEntry("temperature", 0.30)
        .containsEntry("seed", 7);
    assertThat(s.promptProfile()).isEqualTo("qwen");
  }

  @Test
  void optionalThinkingFollowsTheRoute() {
    ModelProfile p = profile("q", List.of("completion", "thinking"), List.of(true, false));
    var off =
        ModelRouter.resolve(
            TaskType.QUICK_TASK, route(TaskType.QUICK_TASK, null), "q", false, p, 800);
    assertThat(off.think()).isFalse();
    assertThat(off.options()).containsEntry("num_predict", 1200);
    var on =
        ModelRouter.resolve(
            TaskType.QUICK_TASK, route(TaskType.QUICK_TASK, true), "q", false, p, 800);
    assertThat(on.think()).isTrue();
    assertThat(on.options()).containsEntry("num_predict", 2000);
  }

  @Test
  void contextIsClampedToTheModelMaximum() {
    ModelProfile small =
        new ModelProfile(
            "s",
            "d",
            "llama",
            "",
            "",
            1,
            List.of("completion"),
            4096,
            null,
            null,
            null,
            1,
            1,
            1,
            true);
    var s =
        ModelRouter.resolve(
            TaskType.EXPLANATION, route(TaskType.EXPLANATION, null), "s", false, small, 0);
    assertThat(s.numCtx()).isEqualTo(4096);
    assertThat(s.promptProfile()).isEqualTo("llama");
  }

  @Test
  void incompatibleModelsAreRejected() {
    ModelProfile embedding =
        new ModelProfile(
            "bge-m3:latest",
            "d",
            "bert",
            "",
            "",
            1,
            List.of("embedding"),
            8192,
            1024,
            1024,
            null,
            null,
            null,
            null,
            true);
    assertThatThrownBy(() ->
            ModelRouter.resolve(
                TaskType.EXPLANATION,
                route(TaskType.EXPLANATION, null),
                "bge-m3:latest",
                false,
                embedding,
                0))
        .isInstanceOfSatisfying(
            ApiException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.MODEL_INCOMPATIBLE));
    assertThatThrownBy(() ->
            ModelRouter.resolve(
                TaskType.EMBEDDING,
                route(TaskType.EMBEDDING, null),
                "qwen3:4b",
                false,
                profile("qwen3:4b", List.of("completion"), null),
                0))
        .isInstanceOfSatisfying(
            ApiException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.MODEL_INCOMPATIBLE));
  }

  // ------------------------------------------------------------- gate (FR-137)

  @Test
  void gateServesInteractiveBeforeBackground() throws Exception {
    GenerationGate gate = new GenerationGate(() -> 1);
    List<String> order = new CopyOnWriteArrayList<>();
    GenerationGate.Permit first = gate.acquire(true, Duration.ofSeconds(5));
    CountDownLatch done = new CountDownLatch(2);
    Thread background =
        Thread.ofVirtual()
            .start(() -> {
              try (var p = gate.acquire(false, Duration.ofSeconds(5))) {
                order.add("background");
              }
              done.countDown();
            });
    awaitWaiting(gate, 1);
    Thread interactive =
        Thread.ofVirtual()
            .start(() -> {
              try (var p = gate.acquire(true, Duration.ofSeconds(5))) {
                order.add("interactive");
              }
              done.countDown();
            });
    awaitWaiting(gate, 2);
    first.close();
    assertThat(done.await(5, TimeUnit.SECONDS)).isTrue();
    background.join();
    interactive.join();
    assertThat(order).containsExactly("interactive", "background");
    assertThat(gate.active()).isZero();
  }

  @Test
  void gateTimesOutWithGenerationBusy() {
    GenerationGate gate = new GenerationGate(() -> 1);
    try (var held = gate.acquire(true, Duration.ofSeconds(1))) {
      assertThatThrownBy(() -> gate.acquire(true, Duration.ofMillis(100)))
          .isInstanceOfSatisfying(
              ApiException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.GENERATION_BUSY));
      assertThat(gate.waiting()).isZero();
    }
    // released exactly once even if closed twice
    var p = gate.acquire(false, Duration.ofSeconds(1));
    p.close();
    p.close();
    assertThat(gate.active()).isZero();
  }

  private static void awaitWaiting(GenerationGate gate, int n) throws InterruptedException {
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
    while (gate.waiting() < n && System.nanoTime() < deadline) {
      Thread.sleep(5);
    }
    assertThat(gate.waiting()).isEqualTo(n);
  }

  // ------------------------------------------------------------- structured output (AI_PIPELINE
  // §6)

  private final StructuredOutputRunner structured =
      new StructuredOutputRunner(JsonMapper.builder().build());

  @Test
  void structuredOutputStripsThinkBlocksAndFences() {
    var check =
        structured.check(
            "test-answer",
            "<think>reasoning</think>\n```json\n{\"answer\":\"42\",\"confidence\":0.9}\n```");
    assertThat(check.valid()).isTrue();
    assertThat(check.value().get("answer").asString()).isEqualTo("42");
  }

  @Test
  void structuredOutputReportsSchemaErrorsAndBuildsRepairPrompt() {
    var check = structured.check("test-answer", "{\"answer\":\"\",\"confidence\":3,\"x\":1}");
    assertThat(check.valid()).isFalse();
    assertThat(check.errors()).hasSizeGreaterThanOrEqualTo(3);
    assertThat(structured.repairPrompt(check.errors()))
        .contains("JSON only")
        .contains("confidence");
    var notJson = structured.check("test-answer", "Sure! Here is the answer: 42");
    assertThat(notJson.valid()).isFalse();
    assertThat(notJson.errors()).containsExactly("The answer is not valid JSON.");
  }

  @Test
  void schemaNamesCannotEscapeTheSchemaFolder() {
    assertThatThrownBy(() -> structured.schemaNode("../application"))
        .isInstanceOf(IllegalArgumentException.class);
  }

  // ------------------------------------------------------------- prompt templates (PROMPT_DESIGN
  // §5)

  @Test
  void templatesRenderLatestVersionWithSystemPromptAndNoEscaping() {
    var registry = new PromptTemplateRegistry("classpath*:fixtures/prompts/*/v*.md");
    var rendered = registry.render("test.greeting", Map.of("name", "Ana", "language", "English"));
    assertThat(rendered.version()).isEqualTo(2);
    assertThat(rendered.system()).isEqualTo("Answer in English.");
    assertThat(rendered.user()).isEqualTo("Greet Ana & keep <it> short.");
    assertThat(registry.find("test.greeting", 1)).isPresent();
    assertThatThrownBy(() -> registry.render("test.greeting", Map.of("name", "Ana")))
        .hasMessageContaining("language");
    assertThatThrownBy(() -> registry.latest("nope")).isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void shippedSystemPromptLoads() {
    var registry = new PromptTemplateRegistry();
    var t = registry.latest("system.base");
    assertThat(t.variables()).containsExactly("level_label", "language");
  }

  // ------------------------------------------------------------- error mapping (MODEL_ROUTING
  // §7.7)

  @Test
  void ollamaFailuresMapToUserFacingCodes() {
    record Case(OllamaCallException in, ErrorCode out) {}
    for (Case c :
        List.of(
            new Case(
                new OllamaCallException(OllamaCallException.Kind.UNREACHABLE, "x"),
                ErrorCode.AI_UNAVAILABLE),
            new Case(
                new OllamaCallException(OllamaCallException.Kind.TIMEOUT, "x"),
                ErrorCode.GENERATION_TIMEOUT),
            new Case(
                new OllamaCallException(
                    OllamaCallException.Kind.HTTP_ERROR, 404, "model 'x' not found", null),
                ErrorCode.MODEL_NOT_INSTALLED),
            new Case(
                new OllamaCallException(OllamaCallException.Kind.HTTP_ERROR, 503, "busy", null),
                ErrorCode.AI_BUSY),
            new Case(
                new OllamaCallException(
                    OllamaCallException.Kind.HTTP_ERROR,
                    500,
                    "model requires more system memory",
                    null),
                ErrorCode.MODEL_LOAD_FAILED),
            new Case(
                new OllamaCallException(OllamaCallException.Kind.HTTP_ERROR, 500, "boom", null),
                ErrorCode.AI_ERROR),
            new Case(
                new OllamaCallException(OllamaCallException.Kind.PROTOCOL, "x"),
                ErrorCode.AI_ERROR))) {
      assertThat(AiErrors.map(c.in()).code()).as(c.in().getMessage()).isEqualTo(c.out());
    }
  }

  @Test
  void ifMatchParsesQuotedAndWeakVersions() {
    assertThat(AiController.version("\"3\"")).isEqualTo(3);
    assertThat(AiController.version("W/\"12\"")).isEqualTo(12);
    assertThat(AiController.version(null)).isNull();
    assertThat(AiController.version("*")).isNull();
    assertThatThrownBy(() -> AiController.version("\"abc\"")).isInstanceOf(ApiException.class);
  }
}
