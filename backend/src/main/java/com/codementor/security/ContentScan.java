package com.codementor.security;

import java.util.List;

/**
 * Result of scanning a text file. {@code sensitiveReason} non-null means the whole file must be
 * treated as sensitive (e.g. {@code CONTENT:PRIVATE_KEY}); otherwise {@code maskedRanges} lists the
 * values to hide.
 */
public record ContentScan(String sensitiveReason, List<MaskedRange> maskedRanges) {

  public static final ContentScan CLEAN = new ContentScan(null, List.of());

  public boolean sensitive() {
    return sensitiveReason != null;
  }
}
