package com.codementor.ai.internal;

import com.codementor.ai.TaskType;
import com.codementor.ai.internal.AiWeb.AiSettingsView;
import com.codementor.ai.internal.AiWeb.AiStatusView;
import com.codementor.ai.internal.AiWeb.ConnectionInput;
import com.codementor.ai.internal.AiWeb.ConnectionTestInput;
import com.codementor.ai.internal.AiWeb.ConnectionTestResult;
import com.codementor.ai.internal.AiWeb.ConnectionView;
import com.codementor.ai.internal.AiWeb.HealthCheckInput;
import com.codementor.ai.internal.AiWeb.LoadedModelView;
import com.codementor.ai.internal.AiWeb.MissingModelView;
import com.codementor.ai.internal.AiWeb.ModelInfoView;
import com.codementor.ai.internal.AiWeb.ResetInput;
import com.codementor.ai.internal.AiWeb.RouteInput;
import com.codementor.ai.internal.AiWeb.RoutingInput;
import com.codementor.ai.internal.AiWeb.RoutingView;
import com.codementor.ai.internal.AiWeb.RuntimeInput;
import com.codementor.ai.internal.AiWeb.RuntimeView;
import com.codementor.ai.internal.AiWeb.Updated;
import com.codementor.shared.ApiException;
import com.codementor.shared.ApiPaths;
import com.codementor.shared.ErrorCode;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Local AI settings, discovery, status and health (API_CONTRACTS.md §10, PRD FR-131–142). */
@RestController
@Validated
@Tag(name = "AI")
@RequestMapping(ApiPaths.V1 + "/ai")
class AiController {

  private final AiSettingsService settings;
  private final OllamaStatusService status;
  private final HealthCheckService health;
  private final OllamaClient client;
  private final LoadPolicy loadPolicy;

  AiController(
      AiSettingsService settings,
      OllamaStatusService status,
      HealthCheckService health,
      OllamaClient client,
      LoadPolicy loadPolicy) {
    this.settings = settings;
    this.status = status;
    this.health = health;
    this.client = client;
    this.loadPolicy = loadPolicy;
  }

  @GetMapping("/status")
  @Operation(
      operationId = "getAiStatus",
      summary = "Ollama reachability, missing models, loaded models (cached 10 s)")
  AiStatusView status() {
    var s = status.status();
    return new AiStatusView(
        s.state().name(),
        s.ollamaReachable(),
        s.ollamaVersion(),
        s.baseUrl(),
        s.isLoopback(),
        s.missingModels().stream()
            .map(m ->
                new MissingModelView(m.task(), m.model(), m.fallbackModel(), m.fallbackAvailable()))
            .toList(),
        s.loadedModels(),
        s.checkedAt());
  }

  @GetMapping("/models")
  @Operation(
      operationId = "listModels",
      summary = "Installed models with capabilities and memory estimates")
  List<ModelInfoView> models() {
    return settings.models(false);
  }

  @PostMapping("/models/refresh")
  @Operation(
      operationId = "refreshModels",
      summary = "Re-discover models (and probe embedding dimensions)")
  List<ModelInfoView> refreshModels() {
    status.invalidate();
    return settings.models(true);
  }

  @GetMapping("/models/loaded")
  @Operation(operationId = "listLoadedModels", summary = "Models currently loaded in Ollama")
  List<LoadedModelView> loaded() {
    try {
      return client.ps().stream()
          .map(m ->
              new LoadedModelView(
                  m.name(), m.size(), m.sizeVram(), m.expiresAt(), m.contextLength()))
          .toList();
    } catch (OllamaCallException e) {
      throw AiErrors.map(e);
    }
  }

  @PostMapping("/models/{model}/unload")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  @Operation(operationId = "unloadModel", summary = "Unload a model from memory")
  void unload(@PathVariable String model) {
    try {
      boolean loaded = client.ps().stream().anyMatch(m -> m.name().equals(model));
      if (!loaded) {
        throw new ApiException(ErrorCode.MODEL_NOT_FOUND, model + " isn't loaded.");
      }
      client.unload(model);
      loadPolicy.forget(model);
      status.invalidate();
    } catch (OllamaCallException e) {
      throw AiErrors.map(e);
    }
  }

  @PostMapping("/health-check")
  @Operation(
      operationId = "runHealthCheck",
      summary = "Probe Ollama and each assigned model, one at a time")
  HealthCheckService.Report healthCheck(@RequestBody(required = false) HealthCheckInput input) {
    return health.run(input == null ? null : input.tasks());
  }

  @GetMapping("/connection")
  @Operation(operationId = "getConnection", summary = "Configured Ollama address")
  ResponseEntity<ConnectionView> connection() {
    ConnectionView v = settings.connection();
    return ResponseEntity.ok().eTag(etag(v.version())).body(v);
  }

  @PutMapping("/connection")
  @Operation(
      operationId = "updateConnection",
      summary = "Change the Ollama address (non-local requires confirmation)")
  Updated<ConnectionView> updateConnection(
      @Valid @RequestBody ConnectionInput input,
      @RequestHeader(value = "If-Match", required = false) String ifMatch) {
    return settings.updateConnection(
        input.baseUrl(), Boolean.TRUE.equals(input.confirmNonLoopback()), version(ifMatch));
  }

  @PostMapping("/connection/test")
  @Operation(operationId = "testConnection", summary = "Test an Ollama address without saving it")
  ConnectionTestResult test(@Valid @RequestBody ConnectionTestInput input) {
    return settings.testConnection(input.baseUrl());
  }

  @GetMapping("/routing")
  @Operation(operationId = "getRouting", summary = "Model assigned to each task")
  ResponseEntity<RoutingView> routing() {
    RoutingView v = settings.routing();
    return ResponseEntity.ok().eTag(etag(v.version())).body(v);
  }

  @PutMapping("/routing")
  @Operation(
      operationId = "updateRouting",
      summary = "Assign models to tasks (models must be installed)")
  Updated<RoutingView> updateRouting(
      @Valid @RequestBody RoutingInput input,
      @RequestHeader(value = "If-Match", required = false) String ifMatch) {
    for (RouteInput r : input.routes()) {
      if (r.taskType() == null) {
        throw new ApiException(ErrorCode.VALIDATION_FAILED, "Every route needs a taskType.");
      }
    }
    return settings.updateRouting(input.routes(), version(ifMatch));
  }

  @PutMapping("/routing/{taskType}")
  @Operation(operationId = "updateRoute", summary = "Assign the model for one task")
  AiWeb.RouteUpdated updateRoute(
      @PathVariable TaskType taskType,
      @Valid @RequestBody RouteInput input,
      @RequestHeader(value = "If-Match", required = false) String ifMatch) {
    return settings.updateRoute(taskType, input, version(ifMatch));
  }

  @GetMapping("/runtime")
  @Operation(
      operationId = "getRuntime",
      summary = "Memory mode, keep-alive, concurrency and limits")
  ResponseEntity<RuntimeView> runtime() {
    RuntimeView v = settings.runtime();
    return ResponseEntity.ok().eTag(etag(v.version())).body(v);
  }

  @PutMapping("/runtime")
  @Operation(
      operationId = "updateRuntime",
      summary = "Change memory mode, keep-alive, concurrency and limits")
  Updated<RuntimeView> updateRuntime(
      @Valid @RequestBody RuntimeInput input,
      @RequestHeader(value = "If-Match", required = false) String ifMatch) {
    return settings.updateRuntime(input, version(ifMatch));
  }

  @GetMapping("/settings")
  @Operation(
      operationId = "getAiSettings",
      summary = "Connection, routing and runtime settings together")
  AiSettingsView all() {
    return new AiSettingsView(
        settings.connection(), settings.routing(), settings.runtime(), status());
  }

  @PostMapping("/settings/reset")
  @Operation(operationId = "resetAiSettings", summary = "Restore default AI settings")
  AiWeb.AiSettingsResetView reset(@Valid @RequestBody ResetInput input) {
    if (!Boolean.TRUE.equals(input.confirm())) {
      throw new ApiException(
          ErrorCode.CONFIRMATION_REQUIRED, "Confirm to restore the default AI settings.");
    }
    settings.reset();
    return new AiWeb.AiSettingsResetView(
        settings.connection(), settings.routing(), settings.runtime());
  }

  private static String etag(int version) {
    return "\"" + version + "\"";
  }

  /** Parses {@code If-Match: "3"} (or {@code W/"3"}); absent means last-write-wins. */
  static Integer version(String ifMatch) {
    if (ifMatch == null || ifMatch.isBlank() || ifMatch.equals("*")) {
      return null;
    }
    String digits = ifMatch.replaceAll("[^0-9]", "");
    if (digits.isEmpty() || digits.length() > 9) {
      throw new ApiException(
          ErrorCode.VALIDATION_FAILED, "If-Match must be a settings version like \"3\".");
    }
    return Integer.parseInt(digits);
  }
}
