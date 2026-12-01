package com.codementor.ai.internal;

import com.codementor.ai.TaskType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;
import org.springframework.validation.annotation.Validated;

/**
 * Boot-time AI defaults ({@code codementor.ai.*}). User-editable values live in the database
 * ({@code ai_runtime_config}, {@code model_route}); these only seed them and set timeouts.
 *
 * @param defaultOllamaUrl initial Ollama URL ({@code host.docker.internal} when running in Docker)
 * @param loopbackAlias when set (Docker: {@code host.docker.internal}), a stored local Ollama
 *     address such as {@code http://localhost:11434} is reached through this host instead: inside a
 *     container, localhost is the container itself, not the computer Ollama runs on
 */
@Validated
@ConfigurationProperties(prefix = "codementor.ai")
public record AiProperties(
    @NotBlank String defaultOllamaUrl,
    @NotNull Timeouts timeouts,
    Map<TaskType, Duration> taskTotalTimeouts,
    @org.jspecify.annotations.Nullable String loopbackAlias) {

  @ConstructorBinding
  public AiProperties {
    taskTotalTimeouts = taskTotalTimeouts == null ? Map.of() : Map.copyOf(taskTotalTimeouts);
  }

  public AiProperties(String defaultOllamaUrl, Timeouts timeouts) {
    this(defaultOllamaUrl, timeouts, Map.of(), null);
  }

  /** Total generation time for a task (MODEL_ROUTING.md §7.7), else the general total. */
  Duration totalTimeout(TaskType task) {
    return taskTotalTimeouts.getOrDefault(task, timeouts.total());
  }

  /** Timeouts (MODEL_ROUTING.md §7.7). */
  public record Timeouts(
      @NotNull Duration connect,
      @NotNull Duration status,
      @NotNull Duration show,
      @NotNull Duration embed,
      @NotNull Duration firstByte,
      @NotNull Duration idle,
      @NotNull Duration total,
      @NotNull Duration gateWait) {}
}
