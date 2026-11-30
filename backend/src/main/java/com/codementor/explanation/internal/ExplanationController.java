package com.codementor.explanation.internal;

import com.codementor.explanation.internal.ExplanationWeb.ExplanationRequest;
import com.codementor.explanation.internal.ExplanationWeb.GeneratedText;
import com.codementor.shared.ApiPaths;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.UUID;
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

  @GetMapping("/projects/{projectId}/explanations/{explanationId}")
  @Operation(operationId = "getExplanation", summary = "A stored explanation")
  GeneratedText get(@PathVariable UUID projectId, @PathVariable UUID explanationId) {
    return service.get(projectId, explanationId);
  }
}
