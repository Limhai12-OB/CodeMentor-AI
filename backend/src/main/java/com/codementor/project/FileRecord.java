package com.codementor.project;

import com.codementor.security.MaskedRange;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * One inventoried file or directory (DATABASE_DESIGN.md §4.3), produced by the ingestion SCANNING
 * stage. {@code path} is normalised ({@link com.codementor.workspace.PathRules}).
 */
public record FileRecord(
    String path,
    Kind kind,
    @Nullable String extension,
    @Nullable String language,
    @Nullable String role,
    long sizeBytes,
    @Nullable Integer childCount,
    @Nullable Integer lineCount,
    @Nullable Integer loc,
    @Nullable String sha256,
    @Nullable String encoding,
    boolean binary,
    @Nullable String ignoreReason,
    @Nullable String sensitiveReason,
    List<MaskedRange> maskedRanges) {

  public enum Kind {
    FILE,
    DIR
  }
}
