package com.codementor.project;

import com.codementor.security.MaskedRange;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** A file of the inventory as later stages see it (analysis, indexing). */
public record InventoryFile(
    UUID id,
    String path,
    @Nullable String language,
    @Nullable String role,
    long sizeBytes,
    @Nullable Integer loc,
    @Nullable Integer lineCount,
    @Nullable String sha256,
    @Nullable String encoding,
    boolean binary,
    @Nullable String ignoreReason,
    @Nullable String sensitiveReason,
    List<MaskedRange> maskedRanges,
    String parseStatus) {

  public boolean ignored() {
    return ignoreReason != null;
  }

  public boolean sensitive() {
    return sensitiveReason != null;
  }
}
