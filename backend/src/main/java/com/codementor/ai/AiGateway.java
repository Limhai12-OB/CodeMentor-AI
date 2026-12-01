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

  /**
   * The model routed to {@link TaskType#EMBEDDING} with its verified dimension (probed with a real
   * embed call if not yet known). Throws {@code AI_UNAVAILABLE}/{@code MODEL_NOT_INSTALLED}.
   */
  EmbeddingModelInfo embeddingModel();

  /**
   * True while an interactive generation runs or waits. Background embedding yields to it
   * (MODEL_ROUTING.md §8).
   */
  boolean interactiveGenerationActive();

  /**
   * The model currently assigned to a task in AI settings (not checked for availability). Used as a
   * cache-key part: a cached artefact made with another model is shown as possibly outdated.
   */
  String configuredModel(TaskType task);

  /**
   * The "Prefetch next lesson" setting (LESSON_GENERATION.md §4.4; BALANCED on, LOW_MEMORY off).
   */
  boolean prefetchNextLesson();

  /** The "Coach notes" setting (ASSESSMENT_ENGINE.md §7.2): off by default. */
  boolean coachNotesEnabled();

  /** The active version of a prompt template (a cache-key part, PROMPT_DESIGN.md §9). */
  int promptVersion(String templateId);

  /** Cancels a running generation; returns false if it already finished. */
  boolean cancel(String generationId);
}
