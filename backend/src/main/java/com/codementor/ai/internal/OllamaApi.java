package com.codementor.ai.internal;

import java.util.List;
import java.util.Map;
import tools.jackson.databind.JsonNode;

/**
 * Data shapes of the documented Ollama REST API fields we use (docs.ollama.com/api, read
 * 2026-11-29; see MODEL_ROUTING.md §7). Unknown fields are ignored when parsing.
 */
final class OllamaApi {

  private OllamaApi() {}

  /** Entry of {@code GET /api/tags}. */
  record TagModel(
      String name,
      String digest,
      long size,
      String family,
      String parameterSize,
      String quantization) {}

  /** Relevant parts of {@code POST /api/show}. */
  record ShowResponse(
      List<String> capabilities, JsonNode thinkingValues, Map<String, JsonNode> modelInfo) {}

  /** Entry of {@code GET /api/ps}. */
  record RunningModel(
      String name, long size, long sizeVram, String expiresAt, Integer contextLength) {}

  /** Chat call parameters ({@code POST /api/chat}). */
  record ChatCall(
      String model,
      List<Message> messages,
      JsonNode format,
      Map<String, Object> options,
      Boolean think,
      String keepAlive) {}

  record Message(String role, String content) {}

  /** Final statistics of a chat call; durations in nanoseconds as reported by Ollama. */
  record Stats(
      Long totalNs,
      Long loadNs,
      Integer promptEvalCount,
      Long promptEvalNs,
      Integer evalCount,
      Long evalNs) {

    Double tokensPerSecond() {
      if (evalCount == null || evalNs == null || evalNs == 0) {
        return null;
      }
      return evalCount / (evalNs / 1e9);
    }
  }

  /** Accumulated result of a (streamed) chat call. */
  record ChatOutcome(
      String content,
      String thinking,
      String doneReason,
      Stats stats,
      Long firstTokenMs,
      Long firstContentMs,
      long wallMs,
      boolean cancelled) {}

  /** Response of {@code POST /api/embed}. */
  record EmbedResponse(
      List<float[]> embeddings, Long loadNs, Long totalNs, Integer promptEvalCount) {}
}
