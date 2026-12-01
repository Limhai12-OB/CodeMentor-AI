package com.codementor.ai.internal;

import com.codementor.ai.AiGateway;
import com.codementor.ai.GenerationRequest;
import com.codementor.ai.GenerationRequest.ChatMessage;
import com.codementor.ai.GenerationResult;
import com.codementor.ai.GenerationStats;
import com.codementor.ai.StreamListener;
import com.codementor.ai.StructuredOutput;
import com.codementor.ai.StructuredResult;
import com.codementor.ai.TaskType;
import com.codementor.ai.internal.GenerationLog.Outcome;
import com.codementor.ai.internal.OllamaApi.ChatCall;
import com.codementor.ai.internal.OllamaApi.ChatOutcome;
import com.codementor.ai.internal.OllamaApi.Message;
import com.codementor.ai.internal.OllamaClient.CallTimeouts;
import com.codementor.ai.internal.OllamaClient.CancelToken;
import com.codementor.ai.internal.PromptTemplateRegistry.RenderedPrompt;
import com.codementor.shared.ApiException;
import com.codementor.shared.ErrorCode;
import com.codementor.shared.Ids;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;

/**
 * {@link AiGateway} implementation (AI_PIPELINE.md §2): router → availability check → generation
 * gate → load policy → Ollama (always streamed internally to measure first-token time and allow
 * cancellation) → metadata log. Never logs prompt or response text.
 */
@Service
class DefaultAiGateway implements AiGateway {

  private static final Logger log = LoggerFactory.getLogger(DefaultAiGateway.class);

  private final ModelRouter router;
  private final GenerationGate gate;
  private final LoadPolicy loadPolicy;
  private final OllamaClient client;
  private final PromptTemplateRegistry templates;
  private final StructuredOutputRunner structured;
  private final GenerationLog generationLog;
  private final AiProperties properties;
  private final OllamaStatusService status;
  private final ModelCatalog catalog;
  private final Map<String, CancelToken> running = new ConcurrentHashMap<>();
  static long RETRY_DELAY_MS = 2000; // lowered in tests

  DefaultAiGateway(
      ModelRouter router,
      GenerationGate gate,
      LoadPolicy loadPolicy,
      OllamaClient client,
      PromptTemplateRegistry templates,
      StructuredOutputRunner structured,
      GenerationLog generationLog,
      AiProperties properties,
      OllamaStatusService status,
      ModelCatalog catalog) {
    this.router = router;
    this.gate = gate;
    this.loadPolicy = loadPolicy;
    this.client = client;
    this.templates = templates;
    this.structured = structured;
    this.generationLog = generationLog;
    this.properties = properties;
    this.status = status;
    this.catalog = catalog;
  }

  @Override
  public GenerationResult generate(GenerationRequest request) {
    return stream(request, StreamListener.NONE);
  }

  @Override
  public GenerationResult stream(GenerationRequest request, StreamListener listener) {
    return rerouteIfModelVanished(() -> {
      Prepared p = prepare(request);
      return run(request, p, p.messages(), null, listener, 0, false).result();
    });
  }

  @Override
  public <T> StructuredResult<T> generateStructured(
      GenerationRequest request, StructuredOutput<T> output) {
    return rerouteIfModelVanished(() -> structuredOnce(request, output));
  }

  /**
   * The installed-model list is cached for up to 30 s. If Ollama reports that the routed model no
   * longer exists (removed meanwhile), refresh the list and route once more, so the configured
   * fallback is used instead of failing (MODEL_ROUTING.md §5).
   */
  private <R> R rerouteIfModelVanished(java.util.function.Supplier<R> attempt) {
    try {
      return attempt.get();
    } catch (ModelVanished e) {
      catalog.invalidate();
      status.invalidate();
      try {
        return attempt.get();
      } catch (ModelVanished again) {
        throw again.mapped;
      }
    }
  }

  /** Internal signal: Ollama answered 404 for the model we routed to. */
  private static final class ModelVanished extends RuntimeException {
    final ApiException mapped;

    ModelVanished(ApiException mapped) {
      super(mapped.getMessage(), null, false, false);
      this.mapped = mapped;
    }
  }

  private <T> StructuredResult<T> structuredOnce(
      GenerationRequest request, StructuredOutput<T> output) {
    Prepared p = prepare(request);
    JsonNode schema = structured.schemaNode(output.schemaName());
    List<Message> messages = new ArrayList<>(p.messages());
    messages.add(
        new Message(
            "user",
            "Respond with JSON only (no prose, no code fences) that matches this JSON Schema:\n"
                + schema.toString()));

    Run first = run(request, p, messages, schema, StreamListener.NONE, 0, true);
    StructuredOutputRunner.Check check =
        structured.check(output.schemaName(), first.result().content());
    if (check.valid()) {
      logRun(request, p, first, Outcome.OK, 0, false);
      return new StructuredResult<>(
          structured.convert(check.value(), output.type()), false, first.result());
    }
    // Measured (P2-14): an always-thinking model can spend the whole output budget on reasoning
    // and return no answer at all. A repair attempt would fail the same way, so stop here.
    if (first.result().truncated() && first.result().content().isBlank()) {
      logRun(request, p, first, Outcome.INVALID_OUTPUT, 1, false);
      throw new ApiException(
          ErrorCode.INVALID_OUTPUT,
          first.result().model()
              + " used its whole output budget on reasoning and produced no answer.",
          "Choose a non-reasoning model for "
              + request.task().label()
              + " in AI settings, or raise the thinking allowance.",
          Map.of("doneReason", "length"));
    }
    // One bounded repair attempt with the validation errors (AI_PIPELINE.md §6).
    messages.add(new Message("assistant", first.result().content()));
    messages.add(new Message("user", structured.repairPrompt(check.errors())));
    Run second =
        run(request, p, messages, schema, StreamListener.NONE, check.errors().size(), true);
    StructuredOutputRunner.Check retry =
        structured.check(output.schemaName(), second.result().content());
    if (retry.valid()) {
      logRun(request, p, second, Outcome.REPAIRED, check.errors().size(), true);
      return new StructuredResult<>(
          structured.convert(retry.value(), output.type()), true, second.result());
    }
    logRun(request, p, second, Outcome.INVALID_OUTPUT, retry.errors().size(), true);
    throw new ApiException(
        ErrorCode.INVALID_OUTPUT,
        "The model's answer didn't match the expected format, even after one correction.",
        "Try again, or choose another model for " + request.task().label() + " in AI settings.",
        Map.of("problems", retry.errors()));
  }

  @Override
  public List<float[]> embed(List<String> inputs) {
    if (inputs.isEmpty()) {
      return List.of();
    }
    failFastIfUnavailable();
    ModelRouter.Selection selection = router.select(TaskType.EMBEDDING);
    try {
      loadPolicy.prepare(selection.model(), 0, true);
      var response = client.embed(selection.model(), inputs, loadPolicy.keepAlive(true));
      return response.embeddings();
    } catch (OllamaCallException e) {
      throw AiErrors.map(e);
    }
  }

  @Override
  public com.codementor.ai.EmbeddingModelInfo embeddingModel() {
    failFastIfUnavailable();
    ModelRouter.Selection selection = router.select(TaskType.EMBEDDING);
    ModelProfile profile = catalog.profile(selection.model()).orElse(null);
    Integer dim = profile == null ? null : profile.verifiedEmbeddingDim();
    if (dim == null) {
      try {
        dim = catalog.probeEmbeddingDimension(selection.model());
      } catch (OllamaCallException e) {
        throw AiErrors.map(e);
      }
    }
    return new com.codementor.ai.EmbeddingModelInfo(
        selection.model(), profile == null ? null : profile.digest(), dim);
  }

  @Override
  public boolean interactiveGenerationActive() {
    return gate.interactiveBusy();
  }

  @Override
  public String configuredModel(TaskType task) {
    return router.configured(task);
  }

  @Override
  public boolean prefetchNextLesson() {
    return router.prefetchNextLesson();
  }

  @Override
  public boolean coachNotesEnabled() {
    return router.coachNotesEnabled();
  }

  @Override
  public int promptVersion(String templateId) {
    return templates.latest(templateId).version();
  }

  @Override
  public boolean cancel(String generationId) {
    CancelToken token = running.get(generationId);
    if (token == null) {
      return false;
    }
    token.cancel();
    return true;
  }

  // ------------------------------------------------------------------------------------------

  private record Prepared(
      ModelRouter.Selection selection,
      List<Message> messages,
      String templateId,
      Integer templateVersion) {}

  private record Run(GenerationResult result, ChatOutcome outcome) {}

  private Prepared prepare(GenerationRequest request) {
    failFastIfUnavailable();
    ModelRouter.Selection selection = router.select(request.task());
    List<Message> messages = new ArrayList<>();
    String templateId = null;
    Integer version = null;
    if (request.templateId() != null) {
      RenderedPrompt rendered = templates.render(request.templateId(), request.variables());
      templateId = rendered.templateId();
      version = rendered.version();
      if (rendered.system() != null) {
        messages.add(new Message("system", rendered.system()));
      }
      messages.add(new Message("user", rendered.user()));
    } else {
      for (ChatMessage m : request.messages()) {
        messages.add(new Message(m.role(), m.content()));
      }
    }
    return new Prepared(selection, messages, templateId, version);
  }

  private static Map<String, Object> options(ModelRouter.Selection s, GenerationRequest request) {
    if (request.seed() == null) return s.options();
    Map<String, Object> o = new java.util.LinkedHashMap<>(s.options());
    o.put("seed", request.seed());
    return o;
  }

  private Run run(
      GenerationRequest request,
      Prepared p,
      List<Message> messages,
      JsonNode format,
      StreamListener listener,
      int schemaErrors,
      boolean structuredCall) {
    ModelRouter.Selection s = p.selection();
    String generationId = Ids.newId().toString();
    CancelToken token = new CancelToken();
    List<String> warnings = new ArrayList<>();
    try (GenerationGate.Permit permit =
        gate.acquire(request.interactive(), properties.timeouts().gateWait())) {
      running.put(generationId, token);
      warnings.addAll(loadPolicy.prepare(s.model(), s.numCtx(), false));
      listener.onStart(generationId, s.model(), s.fallbackUsed());
      if (listener != StreamListener.NONE && !loadPolicy.isLoaded(s.model()))
        listener.onLoading(s.model());
      ChatCall call =
          new ChatCall(
              s.model(),
              messages,
              format,
              options(s, request),
              s.think(),
              loadPolicy.keepAlive(false));
      CallTimeouts timeouts =
          new CallTimeouts(
              properties.timeouts().firstByte(),
              properties.timeouts().idle(),
              properties.totalTimeout(request.task()));
      OllamaClient.StreamSink sink =
          new OllamaClient.StreamSink() {
            @Override
            public void thinking(String delta) {
              listener.onThinking(delta);
            }

            @Override
            public void content(String delta) {
              listener.onContent(delta);
            }
          };
      ChatOutcome outcome;
      try {
        outcome = client.chat(call, timeouts, sink, token);
      } catch (OllamaCallException e) {
        // 503 (queue full) / 5xx: one retry after 2 s (MODEL_ROUTING.md §7.7). An HTTP status
        // arrives before any token, so nothing has been streamed to the listener yet.
        if (e.kind() != OllamaCallException.Kind.HTTP_ERROR || e.status() < 500) {
          throw e;
        }
        log.info("Ollama returned {} for {}; retrying once in 2 s", e.status(), s.model());
        sleepBeforeRetry();
        outcome = client.chat(call, timeouts, sink, token);
      }
      loadPolicy.afterRun(s.model(), s.numCtx()).ifPresent(warnings::add);
      GenerationResult result = toResult(generationId, s, outcome, warnings);
      Run run = new Run(result, outcome);
      if (!structuredCall) {
        logRun(
            request,
            p,
            run,
            outcome.cancelled() ? Outcome.CANCELLED : Outcome.OK,
            schemaErrors,
            false);
      }
      return run;
    } catch (OllamaCallException e) {
      Outcome outcome =
          switch (e.kind()) {
            case TIMEOUT -> Outcome.TIMEOUT;
            case UNREACHABLE -> Outcome.MODEL_UNAVAILABLE;
            case HTTP_ERROR -> e.status() == 404 ? Outcome.MODEL_UNAVAILABLE : Outcome.ERROR;
            default -> Outcome.ERROR;
          };
      if (e.kind() == OllamaCallException.Kind.UNREACHABLE) {
        status.invalidate();
      }
      logFailure(request, p, outcome);
      log.warn(
          "Generation {} on {} failed: {} {}", request.task(), s.model(), e.kind(), e.getMessage());
      if (e.kind() == OllamaCallException.Kind.HTTP_ERROR && e.status() == 404) {
        throw new ModelVanished(AiErrors.map(e));
      }
      throw AiErrors.map(e);
    } finally {
      running.remove(generationId);
    }
  }

  private static GenerationResult toResult(
      String id, ModelRouter.Selection s, ChatOutcome o, List<String> warnings) {
    var stats = o.stats();
    GenerationStats gs =
        new GenerationStats(
            stats == null || stats.loadNs() == null ? null : stats.loadNs() / 1_000_000,
            o.firstTokenMs(),
            o.firstContentMs(),
            o.wallMs(),
            stats == null ? null : stats.promptEvalCount(),
            stats == null ? null : stats.evalCount(),
            stats == null ? null : stats.tokensPerSecond());
    return new GenerationResult(
        id,
        o.content(),
        o.thinking().isEmpty() ? null : o.thinking(),
        s.model(),
        s.fallbackUsed(),
        o.doneReason(),
        o.cancelled(),
        gs,
        List.copyOf(warnings));
  }

  private void logRun(
      GenerationRequest request,
      Prepared p,
      Run run,
      Outcome outcome,
      int schemaErrors,
      boolean repair) {
    GenerationResult r = run.result();
    generationLog.record(
        new GenerationLog.Entry(
            request.projectId(),
            request.task().name(),
            r.model(),
            p.templateId(),
            p.templateVersion(),
            r.stats().inputTokens(),
            r.stats().outputTokens(),
            null,
            r.stats().loadMs(),
            r.stats().firstTokenMs(),
            r.stats().firstContentMs(),
            r.stats().totalMs(),
            outcome,
            schemaErrors,
            repair,
            r.fallbackUsed()));
  }

  private void logFailure(GenerationRequest request, Prepared p, Outcome outcome) {
    generationLog.record(
        new GenerationLog.Entry(
            request.projectId(),
            request.task().name(),
            p.selection().model(),
            p.templateId(),
            p.templateVersion(),
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            outcome,
            0,
            false,
            p.selection().fallbackUsed()));
  }

  private static void sleepBeforeRetry() {
    try {
      Thread.sleep(RETRY_DELAY_MS);
    } catch (InterruptedException ie) {
      Thread.currentThread().interrupt();
      throw new ApiException(ErrorCode.GENERATION_INTERRUPTED, "Interrupted while retrying.");
    }
  }

  private void failFastIfUnavailable() {
    if (status.knownUnavailable()) {
      throw new ApiException(
          ErrorCode.AI_UNAVAILABLE,
          "Ollama isn't reachable.",
          "Start Ollama (the app, or `ollama serve`) and check the address in AI settings.");
    }
  }
}
