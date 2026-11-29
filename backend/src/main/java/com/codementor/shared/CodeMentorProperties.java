package com.codementor.shared;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.nio.file.Path;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Typed {@code codementor.*} configuration (SYSTEM_ARCHITECTURE.md §5.3). Invalid values fail
 * application startup with a descriptive message.
 */
@Validated
@ConfigurationProperties(prefix = "codementor")
public record CodeMentorProperties(
    @NotNull Path dataDir,
    @Valid @NotNull Server server,
    @Valid @NotNull Cors cors,
    @Valid @NotNull Jobs jobs) {

  /** Local-exposure protections (SECURITY_ARCHITECTURE.md §8). */
  public record Server(@NotEmpty List<String> allowedHosts) {}

  /** Browser origins allowed to call the API (the frontend). */
  public record Cors(@NotEmpty List<String> allowedOrigins) {}

  /** Background job execution (BACKEND_ARCHITECTURE.md §6). */
  public record Jobs(
      @Min(1) @Max(4) int pipelineConcurrency, @Min(5) @Max(120) int heartbeatSeconds) {}
}
