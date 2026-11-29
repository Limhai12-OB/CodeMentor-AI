package com.codementor.ai.internal;

import com.codementor.ai.EmbeddingModelChanged;
import com.codementor.ai.TaskType;
import com.codementor.ai.internal.AiSettings.MemoryMode;
import com.codementor.ai.internal.AiSettings.Route;
import com.codementor.ai.internal.AiSettings.Runtime;
import com.codementor.ai.internal.AiWeb.ConnectionTestResult;
import com.codementor.ai.internal.AiWeb.ConnectionView;
import com.codementor.ai.internal.AiWeb.ModelInfoView;
import com.codementor.ai.internal.AiWeb.RouteInput;
import com.codementor.ai.internal.AiWeb.RouteUpdated;
import com.codementor.ai.internal.AiWeb.RouteView;
import com.codementor.ai.internal.AiWeb.RoutingView;
import com.codementor.ai.internal.AiWeb.RuntimeInput;
import com.codementor.ai.internal.AiWeb.RuntimeView;
import com.codementor.ai.internal.AiWeb.SettingsWarning;
import com.codementor.ai.internal.AiWeb.Updated;
import com.codementor.shared.ApiException;
import com.codementor.shared.ErrorCode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** AI settings use cases (API_CONTRACTS.md §10): validation, optimistic versions, warnings. */
@Service
class AiSettingsService {

  private final AiSettingsStore store;
  private final ModelCatalog catalog;
  private final OllamaClient client;
  private final OllamaStatusService status;
  private final AiProperties properties;
  private final ApplicationEventPublisher events;

  AiSettingsService(
      AiSettingsStore store,
      ModelCatalog catalog,
      OllamaClient client,
      OllamaStatusService status,
      AiProperties properties,
      ApplicationEventPublisher events) {
    this.store = store;
    this.catalog = catalog;
    this.client = client;
    this.status = status;
    this.properties = properties;
    this.events = events;
  }

  // ---------------------------------------------------------------- connection

  ConnectionView connection() {
    Runtime r = store.runtime();
    return new ConnectionView(
        r.connectionVersion(), r.ollamaBaseUrl(), UrlRules.isLocal(r.ollamaBaseUrl()));
  }

  Updated<ConnectionView> updateConnection(
      String baseUrl, boolean confirmNonLoopback, Integer ifMatch) {
    String url = UrlRules.validate(baseUrl);
    boolean local = UrlRules.isLocal(url);
    if (!local && !confirmNonLoopback) {
      throw new ApiException(
          ErrorCode.CONFIRMATION_REQUIRED,
          "This address isn't on this computer. Your code would be sent to " + url + ".",
          "Confirm to use it anyway.");
    }
    if (!store.updateConnection(url, ifMatch)) {
      throw versionConflict();
    }
    catalog.invalidate();
    status.invalidate();
    List<SettingsWarning> warnings = new ArrayList<>();
    if (!local) {
      warnings.add(
          new SettingsWarning("NON_LOOPBACK_URL", "Code and prompts will be sent to " + url + "."));
    }
    return new Updated<>(connection(), warnings);
  }

  ConnectionTestResult testConnection(String baseUrl) {
    String url = UrlRules.validate(baseUrl);
    long start = System.nanoTime();
    try {
      String version = client.version(url);
      return new ConnectionTestResult(
          true, version, (System.nanoTime() - start) / 1_000_000, UrlRules.isLocal(url), null);
    } catch (OllamaCallException e) {
      ApiException mapped = AiErrors.map(e);
      return new ConnectionTestResult(
          false,
          null,
          null,
          UrlRules.isLocal(url),
          Map.of("code", mapped.code().name(), "detail", mapped.detail()));
    }
  }

  // ---------------------------------------------------------------- models

  List<ModelInfoView> models(boolean refresh) {
    try {
      List<ModelProfile> profiles = refresh ? catalog.refresh() : catalog.profiles();
      Map<TaskType, Route> routes = store.routes();
      return profiles.stream()
          .map(p -> {
            List<TaskType> assigned =
                routes.values().stream()
                    .filter(r -> r.model().equals(p.name()))
                    .map(Route::task)
                    .toList();
            int ctx =
                routes.values().stream()
                    .filter(r -> r.model().equals(p.name()) && r.numCtx() != null)
                    .mapToInt(Route::numCtx)
                    .max()
                    .orElse(8192);
            return new ModelInfoView(
                p.name(),
                p.digest(),
                p.sizeBytes(),
                p.family(),
                p.parameterSize(),
                p.quantization(),
                p.capabilities(),
                p.contextLength(),
                // only embedding models have a vector dimension (others report their hidden size)
                !p.isEmbeddingModel()
                    ? null
                    : p.verifiedEmbeddingDim() != null
                        ? p.verifiedEmbeddingDim()
                        : p.embeddingLength(),
                p.thinking().name(),
                assigned,
                p.estimatedResidentBytes(ctx));
          })
          .toList();
    } catch (OllamaCallException e) {
      throw AiErrors.map(e);
    }
  }

  // ---------------------------------------------------------------- routing

  RoutingView routing() {
    Set<String> installed = installedOrLastKnown();
    Map<TaskType, Route> routes = store.routes();
    List<RouteView> views = new ArrayList<>();
    for (TaskType task : TaskType.values()) {
      Route r = routes.get(task);
      String state;
      if (installed.contains(r.model())) {
        state = compatible(task, r.model()) ? "OK" : "INCOMPATIBLE";
      } else if (r.fallbackModel() != null && installed.contains(r.fallbackModel())) {
        state = "FALLBACK";
      } else {
        state = "MISSING";
      }
      views.add(
          new RouteView(
              task,
              task.label(),
              r.model(),
              r.fallbackModel(),
              r.temperature() == null ? null : r.temperature().doubleValue(),
              r.numCtx(),
              r.numPredict(),
              r.seed(),
              r.think(),
              r.embeddingDim(),
              state));
    }
    return new RoutingView(store.runtime().routingVersion(), views);
  }

  @Transactional
  Updated<RoutingView> updateRouting(List<RouteInput> inputs, Integer ifMatch) {
    try {
      if (!store.bumpRoutingVersion(ifMatch)) {
        throw versionConflict();
      }
      List<SettingsWarning> warnings = new ArrayList<>();
      for (RouteInput input : inputs) {
        warnings.addAll(applyRoute(input));
      }
      status.invalidate();
      return new Updated<>(routing(), warnings);
    } finally {
      // the transaction may roll back: never keep possibly-uncommitted values cached
      store.invalidate();
    }
  }

  @Transactional
  RouteUpdated updateRoute(TaskType task, RouteInput input, Integer ifMatch) {
    if (input.taskType() != null && input.taskType() != task) {
      throw new ApiException(
          ErrorCode.VALIDATION_FAILED, "taskType in the body doesn't match the path.");
    }
    Updated<RoutingView> all = updateRouting(List.of(input.withTask(task)), ifMatch);
    RouteView route =
        all.settings().routes().stream()
            .filter(r -> r.taskType() == task)
            .findFirst()
            .orElseThrow();
    return new RouteUpdated(route, all.warnings());
  }

  private List<SettingsWarning> applyRoute(RouteInput input) {
    TaskType task = input.taskType();
    Route current = store.route(task);
    Set<String> installed;
    try {
      installed = catalog.installedNames();
    } catch (OllamaCallException e) {
      throw AiErrors.map(e);
    }
    requireUsable(task, input.model(), installed, "model");
    if (input.fallbackModel() != null) {
      if (task.isEmbedding()) {
        throw new ApiException(
            ErrorCode.VALIDATION_FAILED,
            "Embeddings can't have a fallback model: vectors from another model are incompatible.");
      }
      requireUsable(task, input.fallbackModel(), installed, "fallbackModel");
    }
    List<SettingsWarning> warnings = new ArrayList<>();
    Integer dim = null;
    if (task.isEmbedding()) {
      dim = catalog.probeEmbeddingDimension(input.model());
      if (!input.model().equals(current.model())) {
        events.publishEvent(new EmbeddingModelChanged(current.model(), input.model(), dim));
        warnings.add(
            new SettingsWarning(
                "REINDEX_REQUIRED",
                "Project indexes built with "
                    + current.model()
                    + " must be rebuilt for semantic search."));
      }
    }
    catalog
        .profile(input.model())
        .filter(p -> p.thinking() == ModelProfile.Thinking.ALWAYS)
        .ifPresent(p ->
            warnings.add(
                new SettingsWarning(
                    "MODEL_ALWAYS_THINKS",
                    p.name()
                        + " always reasons before answering; expect slower first responses for "
                        + task.label()
                        + ".")));
    store.upsertRoute(
        new Route(
            task,
            input.model(),
            input.fallbackModel(),
            input.temperatureDecimal(),
            input.numCtx(),
            input.numPredict(),
            input.seed(),
            input.think(),
            dim));
    return warnings;
  }

  private void requireUsable(TaskType task, String model, Set<String> installed, String field) {
    if (!installed.contains(model)) {
      throw new ApiException(
          ErrorCode.MODEL_NOT_INSTALLED,
          model + " isn't installed in Ollama.",
          "Install it with: ollama pull " + model,
          Map.of(
              "errors",
              List.of(
                  Map.of(
                      "field", field, "code", "MODEL_NOT_INSTALLED", "message", "Not installed"))));
    }
    catalog
        .profile(model)
        .ifPresent(p -> {
          boolean ok = task.isEmbedding() ? p.isEmbeddingModel() : p.canGenerate();
          if (!ok) {
            throw new ApiException(
                ErrorCode.MODEL_INCOMPATIBLE,
                model
                    + (task.isEmbedding() ? " isn't an embedding model." : " can't generate text."),
                null,
                Map.of(
                    "errors",
                    List.of(
                        Map.of(
                            "field",
                            field,
                            "code",
                            "MODEL_INCOMPATIBLE",
                            "message",
                            "Not suitable"))));
          }
        });
  }

  // ---------------------------------------------------------------- runtime

  RuntimeView runtime() {
    Runtime r = store.runtime();
    return new RuntimeView(
        r.runtimeVersion(),
        r.memoryMode().name(),
        r.keepAlive(),
        r.memoryCeilingBytes(),
        r.maxConcurrentGenerations(),
        r.thinkingAllowanceTokens(),
        r.warmOnOpen(),
        r.prefetchNextLesson(),
        r.showThinking(),
        r.coachNotesEnabled());
  }

  Updated<RuntimeView> updateRuntime(RuntimeInput in, Integer ifMatch) {
    Runtime c = store.runtime();
    Runtime updated =
        new Runtime(
            c.ollamaBaseUrl(),
            MemoryMode.valueOf(in.memoryMode()),
            in.keepAlive(),
            in.memoryCeilingBytes(),
            in.maxConcurrentGenerations(),
            in.thinkingAllowanceTokens(),
            in.warmOnOpen(),
            in.prefetchNextLesson(),
            in.showThinking(),
            in.coachNotesEnabled(),
            c.logPrompts(),
            c.connectionVersion(),
            c.routingVersion(),
            c.runtimeVersion());
    if (!store.updateRuntime(updated, ifMatch)) {
      throw versionConflict();
    }
    List<SettingsWarning> warnings = new ArrayList<>();
    if (in.maxConcurrentGenerations() > 1) {
      warnings.add(
          new SettingsWarning(
              "HIGH_CONCURRENCY",
              "Running several generations at once can exceed the memory of a 16 GB machine."));
    }
    // MEMORY_CEILING_EXCEEDED: an assigned model alone wouldn't fit under the new ceiling.
    for (Route r : store.routes().values()) {
      catalog
          .profile(r.model())
          .map(p -> p.estimatedResidentBytes(r.numCtx() == null ? 8192 : r.numCtx()))
          .filter(estimate -> estimate > in.memoryCeilingBytes())
          .ifPresent(estimate ->
              warnings.add(
                  new SettingsWarning(
                      "MEMORY_CEILING_EXCEEDED",
                      String.format(
                          "%s (%s) needs about %.1f GB, above the %.1f GB ceiling.",
                          r.model(),
                          r.task().label(),
                          estimate / 1e9,
                          in.memoryCeilingBytes() / 1e9))));
    }
    return new Updated<>(runtime(), warnings.stream().distinct().toList());
  }

  void reset() {
    store.resetToDefaults(properties.defaultOllamaUrl());
    catalog.invalidate();
    status.invalidate();
  }

  /** Installed models; while Ollama is unreachable, the models it last reported. */
  private Set<String> installedOrLastKnown() {
    try {
      return catalog.installedNames();
    } catch (OllamaCallException e) {
      return catalog.lastKnownProfiles().stream()
          .filter(ModelProfile::installed)
          .map(ModelProfile::name)
          .collect(java.util.stream.Collectors.toSet());
    }
  }

  private boolean compatible(TaskType task, String model) {
    return catalog
        .profile(model)
        .map(p -> task.isEmbedding() ? p.isEmbeddingModel() : p.canGenerate())
        .orElse(true);
  }

  private static ApiException versionConflict() {
    return new ApiException(
        ErrorCode.SETTINGS_VERSION_CONFLICT,
        "These settings were changed in another tab or window.",
        "Reload the page and try again.");
  }
}
