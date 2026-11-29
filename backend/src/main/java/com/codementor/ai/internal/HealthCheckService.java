package com.codementor.ai.internal;

import com.codementor.ai.TaskType;
import com.codementor.ai.internal.AiSettings.Route;
import com.codementor.ai.internal.OllamaApi.ChatCall;
import com.codementor.ai.internal.OllamaApi.Message;
import com.codementor.ai.internal.OllamaClient.CallTimeouts;
import com.codementor.ai.internal.OllamaClient.CancelToken;
import com.codementor.shared.ApiException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;

/**
 * Explicit health check (FR-135, MODEL_ROUTING.md §7.3): Ollama reachability, then for each
 * distinct assigned model, sequentially, an availability check and a tiny probe (8-token generation
 * or a single embedding). Models loaded only for the probe are unloaded afterwards so the check
 * never leaves several large models in memory.
 */
@Service
class HealthCheckService {

  enum Overall {
    PASS,
    WARN,
    FAIL
  }

  @io.swagger.v3.oas.annotations.media.Schema(name = "HealthProbe")
  record Probe(
      boolean ok,
      @Nullable Long loadMs,
      @Nullable Long totalMs,
      @Nullable Integer embeddingDim,
      @Nullable Map<String, String> error) {}

  @io.swagger.v3.oas.annotations.media.Schema(name = "HealthTaskResult")
  record TaskResult(
      TaskType task,
      String label,
      String model,
      boolean installed,
      Probe probe,
      List<String> warnings,
      @Nullable String hint) {}

  @io.swagger.v3.oas.annotations.media.Schema(name = "HealthOllama")
  record OllamaResult(boolean reachable, @Nullable String version, @Nullable Long latencyMs) {}

  @io.swagger.v3.oas.annotations.media.Schema(name = "HealthReport")
  record Report(OllamaResult ollama, List<TaskResult> tasks, Overall overall, Instant checkedAt) {}

  private static final long SLOW_FIRST_RESPONSE_MS = 20_000;

  private final OllamaClient client;
  private final ModelCatalog catalog;
  private final AiSettingsStore settings;
  private final GenerationGate gate;
  private final LoadPolicy loadPolicy;
  private final OllamaStatusService status;
  private final Clock clock;

  HealthCheckService(
      OllamaClient client,
      ModelCatalog catalog,
      AiSettingsStore settings,
      GenerationGate gate,
      LoadPolicy loadPolicy,
      OllamaStatusService status,
      Clock clock) {
    this.client = client;
    this.catalog = catalog;
    this.settings = settings;
    this.gate = gate;
    this.loadPolicy = loadPolicy;
    this.status = status;
    this.clock = clock;
  }

  Report run(List<TaskType> only) {
    status.invalidate();
    long start = System.nanoTime();
    String version;
    try {
      version = client.version();
    } catch (OllamaCallException e) {
      List<TaskResult> tasks = new ArrayList<>();
      for (TaskType t : tasks(only)) {
        tasks.add(
            new TaskResult(
                t,
                t.label(),
                settings.route(t).model(),
                false,
                new Probe(false, null, null, null, error(AiErrors.map(e))),
                List.of(),
                "Start Ollama (the app, or `ollama serve`), then run the check again."));
      }
      return new Report(new OllamaResult(false, null, null), tasks, Overall.FAIL, clock.instant());
    }
    long latency = (System.nanoTime() - start) / 1_000_000;
    catalog.refresh();
    Set<String> installed = catalog.installedNames();
    Set<String> residentBefore =
        Set.copyOf(client.ps().stream().map(OllamaApi.RunningModel::name).toList());

    // Probe each distinct model once, sequentially.
    Map<String, Probe> probes = new LinkedHashMap<>();
    List<TaskResult> results = new ArrayList<>();
    try (GenerationGate.Permit permit = gate.acquire(false, Duration.ofMinutes(2))) {
      for (TaskType task : tasks(only)) {
        Route route = settings.route(task);
        String model = route.model();
        if (!installed.contains(model)) {
          List<String> warnings = new ArrayList<>();
          String fallback = route.fallbackModel();
          if (fallback != null && installed.contains(fallback)) {
            warnings.add("Missing; requests would use the fallback " + fallback + ".");
          }
          results.add(
              new TaskResult(
                  task,
                  task.label(),
                  model,
                  false,
                  new Probe(false, null, null, null, Map.of("code", "MODEL_NOT_INSTALLED")),
                  warnings,
                  "ollama pull " + model));
          continue;
        }
        Probe probe =
            probes.computeIfAbsent(
                model, m -> probe(m, task.isEmbedding(), residentBefore.contains(m)));
        List<String> warnings = new ArrayList<>();
        if (probe.ok() && probe.totalMs() != null && probe.totalMs() > SLOW_FIRST_RESPONSE_MS) {
          warnings.add(
              "Slow first response ("
                  + probe.totalMs() / 1000
                  + " s); the model may be swapping or loading from disk.");
        }
        if (task.isEmbedding()
            && probe.embeddingDim() != null
            && route.embeddingDim() != null
            && !probe.embeddingDim().equals(route.embeddingDim())) {
          warnings.add(
              "Embedding dimension is "
                  + probe.embeddingDim()
                  + " but the index expects "
                  + route.embeddingDim()
                  + ".");
        }
        catalog
            .profile(model)
            .filter(p -> p.thinking() == ModelProfile.Thinking.ALWAYS && !task.isEmbedding())
            .ifPresent(p ->
                warnings.add("This model always reasons before answering, which adds latency."));
        results.add(
            new TaskResult(
                task,
                task.label(),
                model,
                true,
                probe,
                warnings,
                probe.ok() ? null : "Check the Ollama log for this model."));
      }
    }
    Overall overall = Overall.PASS;
    for (TaskResult r : results) {
      if (!r.installed() || !r.probe().ok()) {
        overall = Overall.FAIL;
        break;
      }
      if (!r.warnings().isEmpty()) {
        overall = Overall.WARN;
      }
    }
    return new Report(new OllamaResult(true, version, latency), results, overall, clock.instant());
  }

  private Probe probe(String model, boolean embedding, boolean wasResident) {
    String keepAlive = wasResident ? "5m" : "0";
    long start = System.nanoTime();
    try {
      if (embedding) {
        var response = client.embed(model, List.of("health probe"), keepAlive);
        return new Probe(
            true,
            nanosToMs(response.loadNs()),
            (System.nanoTime() - start) / 1_000_000,
            response.embeddings().getFirst().length,
            null);
      }
      ChatCall call =
          new ChatCall(
              model,
              List.of(new Message("user", "Reply with OK.")),
              null,
              Map.of("num_predict", 8, "num_ctx", 512),
              null,
              keepAlive);
      var outcome =
          client.chat(
              call,
              new CallTimeouts(
                  Duration.ofMinutes(2), Duration.ofSeconds(60), Duration.ofMinutes(3)),
              new OllamaClient.StreamSink() {
                @Override
                public void thinking(String delta) {}

                @Override
                public void content(String delta) {}
              },
              new CancelToken());
      if (!wasResident) {
        loadPolicy.forget(model);
      }
      return new Probe(
          true,
          outcome.stats() == null ? null : nanosToMs(outcome.stats().loadNs()),
          outcome.wallMs(),
          null,
          null);
    } catch (OllamaCallException e) {
      return new Probe(
          false, null, (System.nanoTime() - start) / 1_000_000, null, error(AiErrors.map(e)));
    }
  }

  private static List<TaskType> tasks(List<TaskType> only) {
    return only == null || only.isEmpty() ? List.of(TaskType.values()) : only;
  }

  private static Map<String, String> error(ApiException e) {
    return Map.of("code", e.code().name(), "detail", e.detail());
  }

  private static Long nanosToMs(Long ns) {
    return ns == null ? null : ns / 1_000_000;
  }
}
