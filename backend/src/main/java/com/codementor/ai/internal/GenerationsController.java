package com.codementor.ai.internal;

import com.codementor.ai.AiGateway;
import com.codementor.shared.ApiException;
import com.codementor.shared.ApiPaths;
import com.codementor.shared.ErrorCode;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Cancels a running streamed generation (API_CONTRACTS.md §6.3, FR-139). */
@RestController
@Tag(name = "AI")
@RequestMapping(ApiPaths.V1 + "/generations")
class GenerationsController {

  private final AiGateway gateway;

  GenerationsController(AiGateway gateway) {
    this.gateway = gateway;
  }

  @PostMapping("/{generationId}/cancel")
  @ResponseStatus(HttpStatus.ACCEPTED)
  @Operation(
      operationId = "cancelGeneration",
      summary = "Stop a running generation (404 if it already finished)")
  void cancel(@PathVariable UUID generationId) {
    if (!gateway.cancel(generationId.toString())) {
      throw new ApiException(
          ErrorCode.GENERATION_NOT_FOUND, "This generation isn't running (it may have finished).");
    }
  }
}
