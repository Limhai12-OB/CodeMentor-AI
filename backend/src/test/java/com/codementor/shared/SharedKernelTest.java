package com.codementor.shared;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class SharedKernelTest {

  @Test
  void uuidV7HasVersionVariantAndEmbeddedTimestamp() {
    Instant now = Instant.parse("2026-11-29T05:00:00Z");
    UUID id = Ids.newId(Clock.fixed(now, ZoneOffset.UTC));
    assertThat(id.version()).isEqualTo(7);
    assertThat(id.variant()).isEqualTo(2);
    assertThat(Ids.timestampMillis(id)).isEqualTo(now.toEpochMilli());
  }

  @Test
  void uuidV7SortsByCreationTime() {
    UUID earlier = Ids.newId(Clock.fixed(Instant.ofEpochMilli(1_000), ZoneOffset.UTC));
    UUID later = Ids.newId(Clock.fixed(Instant.ofEpochMilli(2_000), ZoneOffset.UTC));
    assertThat(earlier.toString()).isLessThan(later.toString());
  }

  @Test
  void cursorRoundTrips() {
    CursorPage.Position p =
        new CursorPage.Position(Instant.parse("2026-11-29T05:12:44.123Z"), Ids.newId());
    assertThat(CursorPage.Position.decode(p.encode())).isEqualTo(p);
  }

  @Test
  void malformedCursorIsAValidationError() {
    assertThatThrownBy(() -> CursorPage.Position.decode("not-a-cursor"))
        .isInstanceOf(ApiException.class)
        .extracting(e -> ((ApiException) e).code())
        .isEqualTo(ErrorCode.VALIDATION_FAILED);
  }

  @Test
  void correlationIdAcceptsSafeValuesOnly() {
    assertThat(Correlation.acceptOrGenerate("abc-123")).isEqualTo("abc-123");
    assertThat(Correlation.acceptOrGenerate("bad value\nwith newline")).isNotEqualTo("bad value");
    assertThat(Correlation.acceptOrGenerate(null)).hasSize(36);
    assertThat(Correlation.acceptOrGenerate("x".repeat(65))).hasSize(36);
  }

  @Test
  void errorCodesMapToStatusAndTypeUri() {
    assertThat(ErrorCode.JOB_NOT_FOUND.status().value()).isEqualTo(404);
    assertThat(ErrorCode.JOB_NOT_FOUND.typeUri())
        .isEqualTo("https://codementor.local/problems/job-not-found");
    assertThat(ErrorCode.forStatus(404)).isEqualTo(ErrorCode.RESOURCE_NOT_FOUND);
    assertThat(ErrorCode.forStatus(503)).isEqualTo(ErrorCode.INTERNAL_ERROR);
    assertThat(ErrorCode.forStatus(418)).isEqualTo(ErrorCode.VALIDATION_FAILED);
  }
}
