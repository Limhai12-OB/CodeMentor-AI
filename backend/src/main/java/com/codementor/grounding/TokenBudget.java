package com.codementor.grounding;

/**
 * Token estimates and the context budget (RAG_SPECIFICATION.md §8.1). Estimates start at 3.2
 * chars/token for code and 4.0 for prose, plus a 3% margin; calibration from Ollama's
 * prompt_eval_count arrives with the explanation phase.
 */
public final class TokenBudget {

  private TokenBudget() {}

  public static int code(String text) {
    return (int) Math.ceil(text.length() / 3.2 * 1.03);
  }

  public static int prose(String text) {
    return (int) Math.ceil(text.length() / 4.0 * 1.03);
  }

  /** {@code numCtx − reserved − systemTokens − 8% safety}. Never negative. */
  public static int contextBudget(int numCtx, int reservedForOutput, int systemTokens) {
    int safety = (int) Math.ceil(numCtx * 0.08);
    return Math.max(0, numCtx - reservedForOutput - systemTokens - safety);
  }
}
