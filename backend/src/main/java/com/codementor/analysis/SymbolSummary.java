package com.codementor.analysis;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** A symbol in lists and references (API_CONTRACTS.md §6.1). */
@Schema(name = "SymbolSummary")
public record SymbolSummary(
    UUID id,
    String kind,
    String name,
    String qualifiedName,
    @Nullable String signature,
    UUID fileId,
    String path,
    int startLine,
    int endLine,
    List<String> roles,
    boolean synthetic) {}
