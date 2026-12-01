package com.codementor.ai.internal;

import com.codementor.ai.TaskType;
import com.codementor.ai.internal.AiSettings.Route;
import com.codementor.ai.internal.ModelProfile.Thinking;
import com.codementor.shared.ApiException;
import com.codementor.shared.ErrorCode;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import org.springframework.stereotype.Component;

/**
 * Resolves a task to a model and generation options (MODEL_ROUTING.md §5). Availability is checked
 * against Ollama's installed models before every inference; a configured fallback is used (and
 * disclosed) when the primary is missing — never for embeddings, whose vectors would be
 * incompatible.
 */
@Component
class ModelRouter {

  /** Resolved model and request options. */
  record Selection(
      TaskType task,
      String model,
      boolean fallbackUsed,
      Map<String, Object> options,
      Boolean think,
      boolean thinkingExpected,
      int numCtx,
      String promptProfile) {}

  private final AiSettingsStore settings;
  private final ModelCatalog catalog;

  ModelRouter(AiSettingsStore settings, ModelCatalog catalog) {
    this.settings = settings;
    this.catalog = catalog;
  }

  boolean prefetchNextLesson() {
    return settings.runtime().prefetchNextLesson();
  }

  boolean coachNotesEnabled() {
    return settings.runtime().coachNotesEnabled();
  }

  /** The model assigned in settings, without availability checks. */
  String configured(TaskType task) {
    return settings.route(task).model();
  }

  Selection select(TaskType task) {
    Route route = settings.route(task);
    boolean fallback = false;
    String model = route.model();
    if (!isInstalled(model)) {
      if (task.isEmbedding()
          || route.fallbackModel() == null
          || !isInstalled(route.fallbackModel())) {
        throw new ApiException(
            ErrorCode.MODEL_NOT_INSTALLED,
            "The model " + model + " assigned to " + task.label() + " isn't installed.",
            "Install it with: ollama pull " + model,
            Map.of("model", model, "task", task.name()));
      }
      model = route.fallbackModel();
      fallback = true;
    }
    ModelProfile profile = catalog.profile(model).orElse(null);
    return resolve(
        task, route, model, fallback, profile, settings.runtime().thinkingAllowanceTokens());
  }

  /** Pure option derivation (unit-tested). */
  static Selection resolve(
      TaskType task,
      Route route,
      String model,
      boolean fallback,
      ModelProfile profile,
      int thinkingAllowance) {
    if (profile != null) {
      boolean ok = task.isEmbedding() ? profile.isEmbeddingModel() : profile.canGenerate();
      if (!ok) {
        throw new ApiException(
            ErrorCode.MODEL_INCOMPATIBLE,
            model + " can't be used for " + task.label() + ".",
            task.isEmbedding()
                ? "Choose an embedding model such as bge-m3."
                : "Choose a chat/completion model.",
            Map.of("model", model, "task", task.name()));
      }
    }
    Thinking thinking = profile == null ? Thinking.NONE : profile.thinking();
    Boolean think =
        switch (thinking) {
          case OPTIONAL -> Boolean.TRUE.equals(route.think());
          case ALWAYS, NONE ->
              null; // sending think:false to an always-thinking model has no effect
        };
    boolean thinkingExpected = thinking == Thinking.ALWAYS || Boolean.TRUE.equals(think);

    int numCtx = route.numCtx() == null ? 8192 : route.numCtx();
    if (profile != null && profile.contextLength() != null) {
      numCtx = Math.min(numCtx, profile.contextLength());
    }
    Map<String, Object> options = new LinkedHashMap<>();
    if (!task.isEmbedding()) {
      options.put("num_ctx", numCtx);
      if (route.numPredict() != null) {
        options.put("num_predict", route.numPredict() + (thinkingExpected ? thinkingAllowance : 0));
      }
      if (route.temperature() != null) {
        options.put("temperature", route.temperature().doubleValue());
      }
      if (route.seed() != null) {
        options.put("seed", route.seed());
      }
    }
    return new Selection(
        task,
        model,
        fallback,
        options,
        think,
        thinkingExpected,
        numCtx,
        promptProfile(profile, model));
  }

  private boolean isInstalled(String model) {
    try {
      return catalog.isInstalled(model);
    } catch (OllamaCallException e) {
      throw AiErrors.map(e);
    }
  }

  static String promptProfile(ModelProfile profile, String model) {
    String family =
        Optional.ofNullable(profile).map(ModelProfile::family).orElse(model).toLowerCase();
    Function<String, Boolean> has = family::contains;
    if (has.apply("qwen")) return "qwen";
    if (has.apply("gemma")) return "gemma";
    if (has.apply("llama")) return "llama";
    return "generic";
  }
}
