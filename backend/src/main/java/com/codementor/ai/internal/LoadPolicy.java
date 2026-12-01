package com.codementor.ai.internal;

import com.codementor.ai.internal.AiSettings.MemoryMode;
import com.codementor.ai.internal.OllamaApi.RunningModel;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Keeps memory use predictable on a 16 GB machine (MODEL_ROUTING.md §6): in BALANCED and LOW_MEMORY
 * mode at most one generation model loaded by CodeMentor stays resident (plus the embedding model);
 * a memory guard warns when resident models would exceed the configured ceiling. Models loaded by
 * other tools are never unloaded automatically.
 */
@Component
class LoadPolicy {

  private static final Logger log = LoggerFactory.getLogger(LoadPolicy.class);

  private final OllamaClient client;
  private final AiSettingsStore settings;
  private final ModelCatalog catalog;
  private final Set<String> loadedByUs = ConcurrentHashMap.newKeySet();

  LoadPolicy(OllamaClient client, AiSettingsStore settings, ModelCatalog catalog) {
    this.client = client;
    this.settings = settings;
    this.catalog = catalog;
  }

  /**
   * Prepares to run {@code model}: unloads other generation models we loaded, then checks the
   * memory ceiling. Returns warnings for the caller to surface.
   */
  List<String> prepare(String model, int numCtx, boolean embedding) {
    MemoryMode mode = settings.runtime().memoryMode();
    List<String> warnings = new ArrayList<>();
    if (mode == MemoryMode.PERFORMANCE) {
      return warnings;
    }
    List<RunningModel> running = client.ps();
    long resident = 0;
    for (RunningModel m : running) {
      boolean ours = loadedByUs.contains(m.name());
      boolean other = !m.name().equals(model);
      boolean isEmbeddingModel =
          catalog.profile(m.name()).map(ModelProfile::isEmbeddingModel).orElse(false);
      if (!embedding && ours && other && !isEmbeddingModel) {
        log.info("Unloading {} before loading {} ({} mode)", m.name(), model, mode);
        client.unload(m.name());
        loadedByUs.remove(m.name());
      } else if (other) {
        resident += m.size();
      }
    }
    boolean alreadyLoaded = running.stream().anyMatch(m -> m.name().equals(model));
    if (!alreadyLoaded) {
      Long estimate =
          catalog.profile(model).map(p -> p.estimatedResidentBytes(numCtx)).orElse(null);
      long ceiling = settings.runtime().memoryCeilingBytes();
      if (estimate != null && resident + estimate > ceiling) {
        warnings.add(
            String.format(
                "Loaded models may exceed the memory ceiling (%.1f GB needed, ceiling %.1f GB); other"
                    + " loaded models may slow generation.",
                (resident + estimate) / 1e9, ceiling / 1e9));
      }
    }
    return warnings;
  }

  /**
   * Whether Ollama already has the model in memory. Unknown (Ollama's process list failed) counts
   * as loaded, so a cold-start notice is never shown by mistake.
   */
  boolean isLoaded(String model) {
    try {
      return client.ps().stream().anyMatch(m -> m.name().equals(model));
    } catch (RuntimeException e) {
      return true;
    }
  }

  /** Keep-alive for a request (LOW_MEMORY unloads embeddings right away). */
  String keepAlive(boolean embedding) {
    var runtime = settings.runtime();
    return switch (runtime.memoryMode()) {
      case LOW_MEMORY -> embedding ? "0" : "1m";
      case PERFORMANCE -> "10m";
      case BALANCED -> runtime.keepAlive();
    };
  }

  /** Records that we loaded a model, and checks for partial CPU offload. */
  Optional<String> afterRun(String model, int numCtx) {
    loadedByUs.add(model);
    try {
      for (RunningModel m : client.ps()) {
        if (m.name().equals(model) && m.size() > 0) {
          catalog.recordObservedResident(
              model, m.contextLength() != null ? m.contextLength() : numCtx, m.size());
          if (m.sizeVram() < m.size()) {
            return Optional.of(
                "Model partially running on CPU: expect slower responses. Consider LOW_MEMORY mode or a smaller context.");
          }
        }
      }
    } catch (OllamaCallException e) {
      log.debug("Could not read /api/ps after run: {}", e.getMessage());
    }
    return Optional.empty();
  }

  void forget(String model) {
    loadedByUs.remove(model);
  }
}
