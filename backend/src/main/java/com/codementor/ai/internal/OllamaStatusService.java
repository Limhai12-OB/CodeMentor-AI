package com.codementor.ai.internal;

import com.codementor.ai.TaskType;
import com.codementor.ai.internal.AiSettings.Route;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;

/**
 * Cheap AI status for the global indicator (FR-136, MODEL_ROUTING.md §7.1). Cached for 10 s; after
 * a failure, re-probing backs off (5 s → 10 s → 30 s) so a stopped Ollama isn't hammered.
 */
@Service
class OllamaStatusService {

  enum State {
    READY,
    DEGRADED,
    UNAVAILABLE
  }

  /** A task whose assigned model is missing; requests use the fallback if it's installed. */
  record MissingModel(
      TaskType task, String model, String fallbackModel, boolean fallbackAvailable) {}

  record Status(
      State state,
      boolean ollamaReachable,
      String ollamaVersion,
      String baseUrl,
      boolean isLoopback,
      List<MissingModel> missingModels,
      List<String> loadedModels,
      Instant checkedAt) {}

  private static final Duration CACHE = Duration.ofSeconds(10);
  private static final Duration[] BACKOFF = {
    Duration.ofSeconds(5), Duration.ofSeconds(10), Duration.ofSeconds(30)
  };

  private final OllamaClient client;
  private final ModelCatalog catalog;
  private final AiSettingsStore settings;
  private final Clock clock;
  private volatile Status cached;
  private volatile int consecutiveFailures;

  OllamaStatusService(
      OllamaClient client, ModelCatalog catalog, AiSettingsStore settings, Clock clock) {
    this.client = client;
    this.catalog = catalog;
    this.settings = settings;
    this.clock = clock;
  }

  Status status() {
    Status current = cached;
    if (current != null && clock.instant().isBefore(current.checkedAt().plus(ttl()))) {
      return current;
    }
    return refresh();
  }

  synchronized Status refresh() {
    String baseUrl = settings.runtime().ollamaBaseUrl();
    boolean loopback = UrlRules.isLocal(baseUrl);
    Status result;
    try {
      String version = client.version();
      Set<String> installed;
      catalog.invalidate();
      installed = catalog.installedNames();
      List<MissingModel> missing = new ArrayList<>();
      for (Map.Entry<TaskType, Route> e : settings.routes().entrySet()) {
        if (!installed.contains(e.getValue().model())) {
          String fallback = e.getValue().fallbackModel();
          missing.add(
              new MissingModel(
                  e.getKey(),
                  e.getValue().model(),
                  fallback,
                  fallback != null && installed.contains(fallback)));
        }
      }
      List<String> loaded = client.ps().stream().map(OllamaApi.RunningModel::name).toList();
      consecutiveFailures = 0;
      result =
          new Status(
              missing.isEmpty() ? State.READY : State.DEGRADED,
              true,
              version,
              baseUrl,
              loopback,
              missing,
              loaded,
              clock.instant());
    } catch (OllamaCallException e) {
      consecutiveFailures++;
      result =
          new Status(
              State.UNAVAILABLE,
              false,
              null,
              baseUrl,
              loopback,
              List.of(),
              List.of(),
              clock.instant());
    }
    cached = result;
    return result;
  }

  /** True if a recent probe found Ollama unreachable (lets callers fail fast). */
  boolean knownUnavailable() {
    Status current = cached;
    return current != null
        && current.state() == State.UNAVAILABLE
        && clock.instant().isBefore(current.checkedAt().plus(ttl()));
  }

  void invalidate() {
    cached = null;
    consecutiveFailures = 0;
  }

  private Duration ttl() {
    if (consecutiveFailures == 0) {
      return CACHE;
    }
    return BACKOFF[Math.min(consecutiveFailures - 1, BACKOFF.length - 1)];
  }
}
