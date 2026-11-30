package com.codementor.explanation.internal;

import com.codementor.explanation.internal.ExplanationWeb.CitationRef;
import com.codementor.explanation.internal.ExplanationWeb.EvidenceRef;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Tutor chat API types (API_CONTRACTS.md §6.4). */
final class ChatWeb {

  private ChatWeb() {}

  @Schema(
      name = "ChatContext",
      description = "Code the learner is looking at: a file, a range of it, or a symbol.")
  record ChatContextInput(
      @Nullable @Size(max = 1000) String path,
      @Nullable @Min(1) @Max(10_000_000) Integer startLine,
      @Nullable @Min(1) @Max(10_000_000) Integer endLine,
      @Nullable UUID symbolId) {}

  @Schema(name = "ChatRequest")
  record ChatRequest(
      @NotBlank @Size(max = 4000) String content, @Nullable @Valid ChatContextInput context) {}

  @Schema(name = "ChatMessage")
  record ChatMessageView(
      UUID id,
      @Schema(allowableValues = {"USER", "ASSISTANT"}) String role,
      String content,
      List<CitationRef> citations,
      List<EvidenceRef> evidence,
      boolean limitedEvidence,
      @Nullable String model,
      @Nullable @Schema(allowableValues = {"OK", "STOPPED", "FAILED"}) String outcome,
      Instant createdAt) {}
}
