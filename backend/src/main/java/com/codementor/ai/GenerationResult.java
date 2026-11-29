package com.codementor.ai;

import java.util.List;

/**
 * Outcome of a generation.
 *
 * @param generationId registry ID (usable for cancellation while running)
 * @param content model answer ({@code message.content}); never includes reasoning
 * @param thinking reasoning text if the model produced any ({@code message.thinking})
 * @param model model actually used
 * @param fallbackUsed whether the routed model was missing and the fallback served the request
 * @param doneReason Ollama's {@code done_reason} (e.g. {@code stop}, {@code length})
 * @param stopped true if cancelled before completion (content is partial)
 * @param stats timing and token counts
 * @param warnings non-fatal notes, e.g. partial CPU offload or memory pressure
 */
public record GenerationResult(
    String generationId,
    String content,
    String thinking,
    String model,
    boolean fallbackUsed,
    String doneReason,
    boolean stopped,
    GenerationStats stats,
    List<String> warnings) {

  /** True if the model stopped because it hit the output limit. */
  public boolean truncated() {
    return "length".equals(doneReason);
  }
}
