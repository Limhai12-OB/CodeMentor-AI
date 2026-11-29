package com.codementor.security.internal.logging;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class LogMaskingPatternsTest {

  @Test
  void masksKnownTokenFormats() {
    String aws = "AKIA" + "ABCDEFGHIJKLMNOP";
    String gh = "ghp_" + "a".repeat(36);
    String masked = LogMaskingPatterns.mask("keys " + aws + " and " + gh + " end");
    assertThat(masked).doesNotContain(aws).doesNotContain(gh);
    assertThat(masked).contains("«masked:AWS_ACCESS_KEY»").contains("«masked:GITHUB_TOKEN»");
  }

  @Test
  void masksPrivateKeyBlocks() {
    String key = "-----BEGIN RSA PRIVATE KEY-----\nMIIEow\n-----END RSA PRIVATE KEY-----";
    assertThat(LogMaskingPatterns.mask("x " + key)).doesNotContain("MIIEow");
  }

  @Test
  void masksPasswordParametersButKeepsKey() {
    assertThat(LogMaskingPatterns.mask("url?user=a&password=hunter2&ssl=true"))
        .isEqualTo("url?user=a&password=«masked»&ssl=true");
  }

  @Test
  void leavesOrdinaryMessagesUntouched() {
    assertThat(LogMaskingPatterns.mask("Job 123 finished in 45 ms"))
        .isEqualTo("Job 123 finished in 45 ms");
    assertThat(LogMaskingPatterns.mask(null)).isNull();
  }
}
