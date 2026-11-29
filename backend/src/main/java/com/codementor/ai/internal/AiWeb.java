package com.codementor.ai.internal;

import com.codementor.ai.TaskType;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/** Request/response bodies of the {@code /ai} API (API_CONTRACTS.md §10). */
final class AiWeb {

  private AiWeb() {}

  @Schema(name = "SettingsWarning")
  record SettingsWarning(
      @Schema(
              allowableValues = {
                "REINDEX_REQUIRED",
                "NON_LOOPBACK_URL",
                "HIGH_CONCURRENCY",
                "MEMORY_CEILING_EXCEEDED",
                "MODEL_ALWAYS_THINKS"
              })
          String code,
      String message) {}

  record Updated<T>(T settings, List<SettingsWarning> warnings) {}

  // status
  @Schema(name = "AiStatus")
  record AiStatusView(
      @Schema(allowableValues = {"READY", "DEGRADED", "UNAVAILABLE"}) String state,
      boolean ollamaReachable,
      @Nullable String ollamaVersion,
      String baseUrl,
      boolean isLoopback,
      List<MissingModelView> missingModels,
      List<String> loadedModels,
      Instant checkedAt) {}

  @Schema(name = "MissingModel")
  record MissingModelView(
      TaskType task, String model, @Nullable String fallbackModel, boolean fallbackAvailable) {}

  // models
  @Schema(name = "ModelInfo")
  record ModelInfoView(
      String name,
      String digest,
      long sizeBytes,
      @Nullable String family,
      @Nullable String parameterSize,
      @Nullable String quantization,
      List<String> capabilities,
      @Nullable Integer contextLength,
      @Nullable Integer embeddingDim,
      @Schema(allowableValues = {"ALWAYS", "OPTIONAL", "NONE"}) String thinking,
      List<TaskType> assignedTo,
      @Nullable Long estimatedResidentBytesAtDefaultCtx) {}

  @Schema(name = "LoadedModel")
  record LoadedModelView(
      String name,
      long sizeBytes,
      long sizeVramBytes,
      @Nullable String expiresAt,
      @Nullable Integer contextLength) {}

  // connection
  @Schema(name = "ConnectionSettings")
  record ConnectionView(int version, String baseUrl, boolean isLoopback) {}

  @Schema(name = "ConnectionInput")
  record ConnectionInput(
      @NotBlank @Size(max = 300) String baseUrl, @Nullable Boolean confirmNonLoopback) {}

  @Schema(name = "ConnectionTestInput")
  record ConnectionTestInput(@NotBlank @Size(max = 300) String baseUrl) {}

  @Schema(name = "ConnectionTestResult")
  record ConnectionTestResult(
      boolean reachable,
      @Nullable String version,
      @Nullable Long latencyMs,
      boolean isLoopback,
      @Nullable Map<String, String> error) {}

  // routing
  @Schema(name = "ModelRoute")
  record RouteView(
      TaskType taskType,
      String label,
      String model,
      @Nullable String fallbackModel,
      @Nullable Double temperature,
      @Nullable Integer numCtx,
      @Nullable Integer numPredict,
      @Nullable Integer seed,
      @Nullable Boolean think,
      @Nullable Integer embeddingDim,
      @Schema(allowableValues = {"OK", "MISSING", "INCOMPATIBLE", "FALLBACK"}) String status) {}

  @Schema(name = "RoutingSettings")
  record RoutingView(int version, List<RouteView> routes) {}

  @Schema(name = "RouteUpdate")
  record RouteUpdated(RouteView route, List<SettingsWarning> warnings) {}

  @Schema(name = "ModelRouteInput")
  record RouteInput(
      @Nullable TaskType taskType,
      @NotBlank @Size(max = 200) String model,
      @Size(max = 200) @Nullable String fallbackModel,
      @DecimalMin("0") @DecimalMax("2") @Nullable Double temperature,
      @Min(512) @Max(131072) @Nullable Integer numCtx,
      @Min(16) @Max(8192) @Nullable Integer numPredict,
      @Nullable Integer seed,
      @Nullable Boolean think) {

    RouteInput withTask(TaskType task) {
      return new RouteInput(
          task, model, fallbackModel, temperature, numCtx, numPredict, seed, think);
    }

    BigDecimal temperatureDecimal() {
      return temperature == null
          ? null
          : BigDecimal.valueOf(temperature).setScale(2, java.math.RoundingMode.HALF_UP);
    }
  }

  @Schema(name = "RoutingInput")
  record RoutingInput(@NotEmpty List<@Valid @NotNull RouteInput> routes) {}

  // runtime
  @Schema(name = "RuntimeSettings")
  record RuntimeView(
      int version,
      @Schema(allowableValues = {"BALANCED", "LOW_MEMORY", "PERFORMANCE"}) String memoryMode,
      String keepAlive,
      long memoryCeilingBytes,
      int maxConcurrentGenerations,
      int thinkingAllowanceTokens,
      boolean warmOnOpen,
      boolean prefetchNextLesson,
      boolean showThinking,
      boolean coachNotesEnabled) {}

  @Schema(name = "RuntimeInput")
  record RuntimeInput(
      @NotNull @Pattern(regexp = "BALANCED|LOW_MEMORY|PERFORMANCE") String memoryMode,
      @NotNull
          @Pattern(regexp = "0|-1|[0-9]{1,4}[smh]", message = "use a duration like 5m, 30s or 1h")
          String keepAlive,
      @Min(1_073_741_824L) @Max(137_438_953_472L) long memoryCeilingBytes,
      @Min(1) @Max(4) int maxConcurrentGenerations,
      @Min(0) @Max(8192) int thinkingAllowanceTokens,
      boolean warmOnOpen,
      boolean prefetchNextLesson,
      boolean showThinking,
      boolean coachNotesEnabled) {}

  @Schema(name = "ResetInput")
  record ResetInput(@NotNull Boolean confirm) {}

  @Schema(name = "HealthCheckInput")
  record HealthCheckInput(@Nullable List<TaskType> tasks) {}

  @Schema(name = "AiSettings")
  record AiSettingsView(
      ConnectionView connection, RoutingView routing, RuntimeView runtime, AiStatusView status) {}

  @Schema(name = "AiSettingsReset")
  record AiSettingsResetView(ConnectionView connection, RoutingView routing, RuntimeView runtime) {}
}
