package com.codementor.ai.internal;

import com.codementor.ai.TaskType;
import java.math.BigDecimal;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/** Settings value types and the shipped defaults (MODEL_ROUTING.md §4–6). */
final class AiSettings {

  private AiSettings() {}

  enum MemoryMode {
    BALANCED,
    LOW_MEMORY,
    PERFORMANCE
  }

  /** Row of {@code ai_runtime_config}. */
  record Runtime(
      String ollamaBaseUrl,
      MemoryMode memoryMode,
      String keepAlive,
      long memoryCeilingBytes,
      int maxConcurrentGenerations,
      int thinkingAllowanceTokens,
      boolean warmOnOpen,
      boolean prefetchNextLesson,
      boolean showThinking,
      boolean coachNotesEnabled,
      boolean logPrompts,
      int connectionVersion,
      int routingVersion,
      int runtimeVersion) {}

  /** Row of {@code model_route}. */
  record Route(
      TaskType task,
      String model,
      String fallbackModel,
      BigDecimal temperature,
      Integer numCtx,
      Integer numPredict,
      Integer seed,
      Boolean think,
      Integer embeddingDim) {}

  static final long DEFAULT_MEMORY_CEILING = 8_053_063_680L; // 7.5 GiB

  /**
   * Initial routing (MODEL_ROUTING.md §4). These are defaults, not conclusions: the Phase 2 model
   * evaluation (docs/MODEL_EVALUATION.md) may change them. bge-m3's 1024 dimensions were verified
   * with a real /api/embed call on 2026-11-29.
   */
  static Map<TaskType, Route> defaultRoutes() {
    Map<TaskType, Route> routes = new EnumMap<>(TaskType.class);
    for (Route r :
        List.of(
            // G6 (Run #5): qwen3:4b returned empty answers (reasoning exhausts the output budget).
            route(TaskType.TUTOR_CHAT, "gemma3:4b", "llama3.2:3b", "0.40", 8192, 1200, null),
            route(TaskType.EXPLANATION, "gemma3:4b", "llama3.2:3b", "0.30", 8192, 1200, null),
            route(TaskType.EXPLANATION_DEEP, "qwen2.5:7b", "qwen3:4b", "0.30", 8192, 1600, null),
            // G5 (Run #4): qwen3:4b failed 3/3 path generations (reasoning exhausts the budget).
            route(TaskType.LESSON_GENERATION, "gemma3:4b", "qwen3:4b", "0.40", 8192, 2000, null),
            // G8 (Run #7): qwen3:4b generated 0/14 quizzes; gemma3:4b 12/14 (verifier stays
            // qwen2.5:7b).
            route(TaskType.QUIZ_GENERATION, "gemma3:4b", "qwen2.5:7b", "0.50", 8192, 2500, null),
            route(TaskType.QUIZ_VERIFICATION, "qwen2.5:7b", "qwen3:4b", "0.00", 6144, 600, 11),
            route(TaskType.ANSWER_EVALUATION, "qwen2.5:7b", "qwen3:4b", "0.00", 6144, 600, 42),
            route(TaskType.QUICK_TASK, "llama3.2:3b", "qwen3:4b", "0.20", 4096, 400, null),
            new Route(
                TaskType.EMBEDDING, "bge-m3:latest", null, null, null, null, null, null, 1024))) {
      routes.put(r.task(), r);
    }
    return routes;
  }

  private static Route route(
      TaskType task,
      String model,
      String fallback,
      String temp,
      int ctx,
      int predict,
      Integer seed) {
    return new Route(task, model, fallback, new BigDecimal(temp), ctx, predict, seed, null, null);
  }
}
