package com.codementor.shared;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * Cursor-paginated response for append-only timelines (API_CONTRACTS.md §2.6). The cursor is an
 * opaque base64url encoding of {@code (createdAt, id)} of the last returned item.
 */
public record CursorPage<T>(List<T> items, @Nullable String nextCursor) {

  public CursorPage {
    items = List.copyOf(items);
  }

  /** Decoded cursor position. */
  public record Position(Instant createdAt, UUID id) {

    public String encode() {
      String raw = createdAt.toString() + "|" + id;
      return Base64.getUrlEncoder()
          .withoutPadding()
          .encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Decodes a cursor produced by {@link #encode()}.
     *
     * @throws ApiException with {@link ErrorCode#VALIDATION_FAILED} if the cursor is malformed
     */
    public static Position decode(String cursor) {
      try {
        String raw = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8);
        int sep = raw.indexOf('|');
        return new Position(
            Instant.parse(raw.substring(0, sep)), UUID.fromString(raw.substring(sep + 1)));
      } catch (RuntimeException e) {
        throw new ApiException(ErrorCode.VALIDATION_FAILED, "The cursor is invalid or expired.");
      }
    }
  }
}
