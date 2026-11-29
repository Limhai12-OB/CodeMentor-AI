package com.codementor.grounding;

import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * One evidence block (RAG_SPECIFICATION.md §8.3). {@code text} is already masked, escaped and
 * numbered with the real file line numbers ({@code "31 | code"}).
 */
public record EvidenceBlock(
    String id,
    UUID fileId,
    String path,
    int startLine,
    int endLine,
    String kind,
    @Nullable String symbol,
    String retrievedVia,
    String text,
    int tokens) {

  /** The tagged block as it appears in a prompt. */
  public String render() {
    return "<evidence id=\""
        + id
        + "\" path=\""
        + PromptText.attribute(path)
        + "\" lines=\""
        + startLine
        + "-"
        + endLine
        + "\" kind=\""
        + PromptText.attribute(kind)
        + "\""
        + (symbol == null ? "" : " symbol=\"" + PromptText.attribute(symbol) + "\"")
        + ">\n"
        + text
        + "\n</evidence>";
  }
}
