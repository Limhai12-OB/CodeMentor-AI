package com.codementor.explanation.internal;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Explanation API types (API_CONTRACTS.md §6.3). */
final class ExplanationWeb {

  private ExplanationWeb() {}

  @Schema(name = "ExplanationTarget", description = "Exactly the fields of its type are used.")
  record TargetInput(
      @NotNull @Pattern(regexp = "FILE|SYMBOL|RANGE|CONCEPT") String type,
      @Nullable @Size(max = 1000) String path,
      @Nullable UUID symbolId,
      @Nullable @Min(1) @Max(10_000_000) Integer startLine,
      @Nullable @Min(1) @Max(10_000_000) Integer endLine,
      @Nullable @Size(max = 200) String concept) {}

  @Schema(name = "ExplanationRequest")
  record ExplanationRequest(
      @NotNull @Valid TargetInput target,
      @NotNull @Pattern(regexp = "BEGINNER|INTERMEDIATE|ADVANCED") String depth,
      @Nullable Boolean regenerate) {}

  @Schema(name = "EvidenceRef")
  record EvidenceRef(
      String id,
      UUID fileId,
      String path,
      int startLine,
      int endLine,
      @Nullable String symbol,
      String retrievedVia) {}

  @Schema(name = "CitationRef")
  record CitationRef(String marker, UUID fileId, String path, int startLine, int endLine) {}

  @Schema(
      name = "RelatedCode",
      description = "Deterministic relation from the analysis (never generated).")
  record RelatedCode(
      UUID symbolId,
      String name,
      String kind,
      String relation,
      @Schema(allowableValues = {"OUT", "IN"}) String direction,
      @Schema(allowableValues = {"EXACT", "NAME_MATCH"}) String confidence,
      String path,
      int line) {}

  @Schema(name = "GeneratedText")
  record GeneratedText(
      UUID id,
      String markdown,
      List<CitationRef> citations,
      List<EvidenceRef> evidence,
      List<RelatedCode> relatedCode,
      boolean limitedEvidence,
      String model,
      boolean fallbackUsed,
      boolean stopped,
      boolean stale,
      Instant createdAt) {}
}
