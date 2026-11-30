package com.codementor.codeintel;

import java.util.List;

/**
 * Deterministic code mutations for debugging questions (ASSESSMENT_ENGINE.md §4.4): the model never
 * invents bugs in the learner's code; an operator applied with syntax-tree positions produces one
 * changed line, and the question is written around that known change. Parsing only: nothing is
 * compiled or executed.
 */
public interface Mutations {

  /**
   * One single-line change. {@code after} is empty when the line is removed. {@code line} is
   * 1-based in the file.
   */
  record Mutation(String operator, int line, String before, String after, String description) {}

  /**
   * Candidate mutations whose changed line lies within {@code startLine..endLine}, in source order.
   * The language follows the file extension (.java, .js/.jsx/.mjs/.cjs, .ts, .tsx); unknown
   * languages or unparsable sources give an empty list.
   */
  List<Mutation> candidates(String path, String source, int startLine, int endLine);
}
