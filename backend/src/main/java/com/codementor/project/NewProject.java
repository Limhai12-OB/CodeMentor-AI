package com.codementor.project;

import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Data for a project being imported (status {@code IMPORTING}). */
public record NewProject(
    UUID id,
    String name,
    SourceType sourceType,
    @Nullable String sourceUrl,
    @Nullable String sourceRef,
    @Nullable String commitSha,
    @Nullable String archiveSha256,
    @Nullable String originalFilename,
    List<String> focusPaths) {}
