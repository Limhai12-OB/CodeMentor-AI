package com.codementor.ai.internal;

import java.util.List;

/**
 * What we know about an installed model, from {@code /api/tags} + {@code /api/show} and our own
 * measurements (table {@code model_profile}).
 *
 * @param thinkingValues raw {@code thinking.values} from {@code /api/show}, e.g. {@code [true]}
 * @param blockCount transformer layers (KV-cache estimate)
 * @param headCountKv KV attention heads
 * @param headDim attention head dimension
 */
record ModelProfile(
    String name,
    String digest,
    String family,
    String parameterSize,
    String quantization,
    long sizeBytes,
    List<String> capabilities,
    Integer contextLength,
    Integer embeddingLength,
    Integer verifiedEmbeddingDim,
    List<Object> thinkingValues,
    Integer blockCount,
    Integer headCountKv,
    Integer headDim,
    boolean installed) {

  /** How a model handles reasoning ("thinking") output. */
  enum Thinking {
    /** Always produces reasoning; {@code think:false} has no effect (e.g. qwen3:4b here). */
    ALWAYS,
    /** Reasoning can be switched on and off. */
    OPTIONAL,
    /** No reasoning output. */
    NONE
  }

  /** Compute buffers and runtime overhead added to the estimate (MODEL_ROUTING.md §2.2). */
  static final long OVERHEAD_BYTES = 400L * 1024 * 1024;

  Thinking thinking() {
    if (!capabilities.contains("thinking") || thinkingValues == null || thinkingValues.isEmpty()) {
      return Thinking.NONE;
    }
    boolean canDisable = thinkingValues.contains(Boolean.FALSE);
    boolean canEnable = thinkingValues.stream().anyMatch(v -> !Boolean.FALSE.equals(v));
    if (canDisable && canEnable) {
      return Thinking.OPTIONAL;
    }
    return canEnable ? Thinking.ALWAYS : Thinking.NONE;
  }

  boolean isEmbeddingModel() {
    return capabilities.contains("embedding");
  }

  boolean canGenerate() {
    return capabilities.contains("completion");
  }

  /** f16 KV cache bytes per token: 2 (K,V) × layers × KV heads × head dim × 2 bytes. */
  Long kvBytesPerToken() {
    if (blockCount == null || headCountKv == null || headDim == null) {
      return null;
    }
    return 2L * blockCount * headCountKv * headDim * 2L;
  }

  /** Estimated resident memory at a context size; {@code null} if the architecture is unknown. */
  Long estimatedResidentBytes(int numCtx) {
    if (isEmbeddingModel()) {
      return sizeBytes + OVERHEAD_BYTES;
    }
    Long perToken = kvBytesPerToken();
    return perToken == null ? null : sizeBytes + perToken * numCtx + OVERHEAD_BYTES;
  }
}
