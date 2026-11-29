package com.codementor.grounding;

import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * An anchor to validate (FR-055): a file (by id or path), an optional symbol (qualified name) and a
 * line range.
 */
public record AnchorRef(
    @Nullable UUID fileId,
    @Nullable String path,
    @Nullable String symbolQualifiedName,
    int startLine,
    int endLine) {}
