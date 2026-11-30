package com.codementor.explanation.internal;

import com.codementor.explanation.internal.ExplanationWeb.CitationRef;
import com.codementor.explanation.internal.ExplanationWeb.ExplanationRequest;
import com.codementor.explanation.internal.ExplanationWeb.GeneratedText;
import com.codementor.shared.ApiPaths;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.MediaType;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/** Deep Dive explanations (API_CONTRACTS.md §6.3). Cancel with POST /generations/{id}/cancel. */
@RestController
@Validated
@Tag(name = "Explanations")
@RequestMapping(ApiPaths.V1)
class ExplanationController {

  private final ExplanationService service;

  ExplanationController(ExplanationService service) {
    this.service = service;
  }

  @PostMapping(
      path = "/projects/{projectId}/explanations",
      produces = MediaType.TEXT_EVENT_STREAM_VALUE)
  @Operation(
      operationId = "explain",
      summary =
          "Explain a file, symbol, range or concept (SSE: queue, meta, thinking, delta, done, error)")
  SseEmitter explain(@PathVariable UUID projectId, @Valid @RequestBody ExplanationRequest request) {
    return service.explain(projectId, request);
  }

  @PostMapping(
      path = "/projects/{projectId}/overview/narrative",
      produces = MediaType.TEXT_EVENT_STREAM_VALUE)
  @Operation(
      operationId = "generateNarrative",
      summary = "Generate (or replay) the Overview AI summary (SSE)")
  SseEmitter narrative(
      @PathVariable UUID projectId,
      @RequestBody(required = false) @Nullable NarrativeRequest request) {
    return service.narrative(
        projectId, request != null && Boolean.TRUE.equals(request.regenerate()));
  }

  @GetMapping("/projects/{projectId}/overview/narrative")
  @Operation(
      operationId = "getNarrative",
      summary = "The latest Overview AI summary (404 NARRATIVE_NOT_GENERATED)")
  GeneratedText getNarrative(@PathVariable UUID projectId) {
    return service.narrative(projectId);
  }

  @PostMapping("/projects/{projectId}/concepts/explain")
  @Operation(
      operationId = "explainConcept",
      summary = "A short explanation of a concept in this project")
  QuickConcept explainConcept(
      @PathVariable UUID projectId, @Valid @RequestBody ConceptRequest request) {
    Map<String, Object> r = service.quickConcept(projectId, request.concept());
    @SuppressWarnings("unchecked")
    List<CitationRef> citations = (List<CitationRef>) r.get("citations");
    return new QuickConcept(
        (String) r.get("concept"),
        (String) r.get("markdown"),
        citations,
        (Boolean) r.get("limitedEvidence"),
        null);
  }

  @Schema(name = "NarrativeRequest")
  record NarrativeRequest(@Nullable Boolean regenerate) {}

  @Schema(name = "ConceptExplainRequest")
  record ConceptRequest(@NotBlank @Size(max = 200) String concept) {}

  @Schema(name = "QuickConcept")
  record QuickConcept(
      String concept,
      String markdown,
      List<CitationRef> citations,
      boolean limitedEvidence,
      @Nullable UUID topicId) {}

  @GetMapping("/projects/{projectId}/explanations/{explanationId}")
  @Operation(operationId = "getExplanation", summary = "A stored explanation")
  GeneratedText get(@PathVariable UUID projectId, @PathVariable UUID explanationId) {
    return service.get(projectId, explanationId);
  }
}
