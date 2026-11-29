package com.codementor.observability.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class ObservabilityUnitTest {

  @Test
  void comparesDottedVersions() {
    assertThat(DatabaseInfo.compareVersions("0.8.7", "0.8.0")).isPositive();
    assertThat(DatabaseInfo.compareVersions("0.7.4", "0.8.0")).isNegative();
    assertThat(DatabaseInfo.compareVersions("0.8", "0.8.0")).isZero();
    assertThat(DatabaseInfo.compareVersions("17.12 (Debian 17.12-1)", "17.2")).isPositive();
  }

  @Test
  void rejectsUnparseableVersions() {
    assertThatThrownBy(() -> DatabaseInfo.compareVersions("beta", "0.8.0"))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void redactsCredentialsAndParametersFromJdbcUrls() {
    assertThat(
            SystemInfoService.redact(
                "jdbc:postgresql://user:secret@localhost:5432/codementor?password=x&ssl=true"))
        .isEqualTo("jdbc:postgresql://localhost:5432/codementor");
    assertThat(SystemInfoService.redact("jdbc:postgresql://localhost:5432/codementor"))
        .isEqualTo("jdbc:postgresql://localhost:5432/codementor");
  }
}
