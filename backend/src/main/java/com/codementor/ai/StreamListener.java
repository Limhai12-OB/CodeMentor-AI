package com.codementor.ai;

/** Receives streamed output. Callbacks run on the generation thread; keep them fast. */
public interface StreamListener {

  /** Called once the model is resolved and generation is about to start. */
  default void onStart(String generationId, String model, boolean fallbackUsed) {}

  /**
   * The model isn't in memory yet, so Ollama loads it before the first token (cold start, S10 E7).
   * Called after {@link #onStart} and only when that is the case.
   */
  default void onLoading(String model) {}

  /** Reasoning tokens (always-thinking models such as qwen3:4b). */
  default void onThinking(String delta) {}

  /** Answer tokens. */
  void onContent(String delta);

  StreamListener NONE = delta -> {};
}
