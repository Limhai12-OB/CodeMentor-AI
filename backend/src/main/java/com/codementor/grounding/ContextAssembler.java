package com.codementor.grounding;

import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * Builds the grounded parts of prompts (RAG_SPECIFICATION.md §8): evidence blocks from masked
 * source with real line numbers, compact escaped facts, and priority packing within a token budget.
 * Sensitive or ignored files fail closed (never evidence).
 */
public interface ContextAssembler {

  /** A candidate for packing: priority (0 = highest) and the share cap of the budget (0..1). */
  record Candidate(EvidenceBlock block, int priority, double shareCap) {}

  /** Packed evidence plus the tokens used and whether anything was left out. */
  record Packed(List<EvidenceBlock> blocks, int tokens, boolean truncated) {
    /** All blocks rendered, separated by blank lines. */
    public String render() {
      StringBuilder b = new StringBuilder();
      for (EvidenceBlock e : blocks) {
        if (b.length() > 0) b.append("\n\n");
        b.append(e.render());
      }
      return b.toString();
    }
  }

  /**
   * An evidence block for lines {@code start..end} of a project file (clamped to the file). Throws
   * {@link SensitiveContentException} for sensitive files and returns null if the file can't be
   * read or isn't part of the project.
   */
  @Nullable EvidenceBlock evidence(
      UUID projectId,
      UUID fileId,
      int start,
      int end,
      String id,
      String kind,
      @Nullable String symbol,
      String retrievedVia);

  /**
   * The whole file with its secrets masked (for parsing, e.g. debugging-question mutations). Throws
   * {@link SensitiveContentException} for sensitive files; null if the file can't be read, is
   * ignored or binary, or isn't part of the project.
   */
  @Nullable String maskedText(UUID projectId, UUID fileId);

  /**
   * Priority packing (RAG §8.2): lower priority values first, each capped at its share of the
   * budget; unused shares cascade to later priorities; blocks are included whole or not at all.
   */
  Packed pack(List<Candidate> candidates, int budgetTokens);

  /** Facts as compact JSON with untrusted strings escaped. */
  String facts(Object facts);

  /** Thrown when a sensitive file would become evidence (fail closed). */
  final class SensitiveContentException extends RuntimeException {
    public SensitiveContentException(String message) {
      super(message);
    }
  }
}
