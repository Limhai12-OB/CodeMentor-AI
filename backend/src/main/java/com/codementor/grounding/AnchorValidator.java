package com.codementor.grounding;

import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * Validates anchors against the index (FR-055): the file exists in the project, is neither
 * sensitive nor ignored, the named symbol exists in that file, and the range lies within the file.
 */
public interface AnchorValidator {

  /** Outcome; when valid, the resolved ids and range. {@code reason} explains a rejection. */
  record Result(
      boolean valid,
      @Nullable UUID fileId,
      @Nullable String path,
      @Nullable UUID symbolId,
      int startLine,
      int endLine,
      @Nullable String reason) {
    public static Result invalid(String reason) {
      return new Result(false, null, null, null, 0, 0, reason);
    }
  }

  Result validate(UUID projectId, AnchorRef anchor);
}
