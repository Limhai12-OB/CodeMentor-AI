package com.codementor.indexing;

import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * Hybrid retrieval for grounded generation (RAG_SPECIFICATION.md §4–5): the same pipeline as user
 * search, with the evidence-strength signal of §5.5. Never returns chunks of sensitive files.
 */
public interface Retrieval {

  /** One retrieved chunk; {@code matchType} is KEYWORD, SEMANTIC, BOTH or SYMBOL. */
  record Chunk(
      UUID chunkId,
      UUID fileId,
      String path,
      int startLine,
      int endLine,
      @Nullable UUID symbolId,
      @Nullable String symbolName,
      double score,
      String matchType) {}

  /**
   * Chunks by fused score, the evidence strength (STRONG, MODERATE, WEAK, NONE) and the effective
   * mode (HYBRID or KEYWORD_ONLY when embeddings aren't available).
   */
  record Result(List<Chunk> chunks, String strength, String effectiveMode) {

    /** FR-081: WEAK or NONE evidence is shown as limited. */
    public boolean limited() {
      return strength.equals("WEAK") || strength.equals("NONE");
    }
  }

  /** Up to {@code limit} (≤ 40) chunks for a natural-language or identifier query. */
  Result retrieve(UUID projectId, String query, int limit);
}
