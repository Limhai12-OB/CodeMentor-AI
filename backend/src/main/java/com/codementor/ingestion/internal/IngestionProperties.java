package com.codementor.ingestion.internal;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Import limits and the configurable filtering strategy ({@code codementor.import.*};
 * SECURITY_ARCHITECTURE.md §3, REPOSITORY_PROCESSING.md §2.4).
 */
@Validated
@ConfigurationProperties(prefix = "codementor.import")
record IngestionProperties(
    @Min(1024) long maxUploadBytes,
    @Min(1024) long maxUncompressedBytes,
    @Min(1) int maxEntries,
    @Min(2) int maxCompressionRatio,
    @Min(0) long ratioCheckAfterBytes,
    @Min(1024) long maxFileBytes,
    @Valid @NotNull Filter filter,
    @Valid @NotNull Github github) {

  /** What is excluded from analysis and indexing (still listed in the tree, marked ignored). */
  record Filter(
      @NotEmpty List<String> ignoredDirectories,
      List<String> ignoredFilePatterns,
      List<String> lockfiles,
      List<String> binaryExtensions,
      List<String> archiveExtensions,
      boolean respectGitignore) {}

  record Github(
      @NotNull String apiBase,
      @NotEmpty List<String> downloadHosts,
      @NotNull Duration connectTimeout,
      @NotNull Duration readTimeout,
      @Min(1024) long maxJsonBytes) {}
}
