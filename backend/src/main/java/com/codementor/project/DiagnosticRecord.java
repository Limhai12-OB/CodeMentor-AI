package com.codementor.project;

import org.jspecify.annotations.Nullable;

/** A processing diagnostic (DATABASE_DESIGN.md §4.4). Messages never contain file content. */
public record DiagnosticRecord(
    @Nullable String filePath,
    String stage,
    String severity,
    String code,
    String message,
    @Nullable Integer line) {}
