package com.codementor.ai;

import java.util.List;

/**
 * The only way other modules use local AI. Every call resolves a model through the router (checking
 * availability first), waits for the generation gate, applies the load policy, and records
 * metadata-only generation logs. Failures surface as {@link com.codementor.shared.ApiException}
 * with AI error codes (MODEL_ROUTING.md §7.7).
 */
public interface AiGateway {

  /** Runs a generation and returns the complete result. */
  GenerationResult generate(GenerationRequest request);

  /**
   * Runs a streaming generation. {@code listener} receives thinking and content deltas as they
   * arrive. The returned result is the same as {@link #generate} once the stream ends.
   */
  GenerationResult stream(GenerationRequest request, StreamListener listener);

  /**
   * Generates JSON constrained by a JSON Schema (sent as Ollama's {@code format}), validates it and
   * repairs once if invalid (AI_PIPELINE.md §6).
   */
  <T> StructuredResult<T> generateStructured(GenerationRequest request, StructuredOutput<T> output);

  /** Embeds texts with the model routed to {@link TaskType#EMBEDDING}; one vector per input. */
  List<float[]> embed(List<String> inputs);

  /** Cancels a running generation; returns false if it already finished. */
  boolean cancel(String generationId);
}
