package com.codementor.ai.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

/** QA-005 (P10-01): nothing an Ollama server sends is read without a bound. */
class OllamaBoundsTest {

  static InputStream bytes(int n) {
    return new ByteArrayInputStream("x".repeat(n).getBytes(StandardCharsets.UTF_8));
  }

  @Test
  void jsonBodiesAreReadUpToTheLimitAndRejectedBeyondIt() throws Exception {
    assertThat(OllamaClient.readBounded(bytes(1000), 1000)).hasSize(1000);
    assertThatThrownBy(() -> OllamaClient.readBounded(bytes(1001), 1000))
        .isInstanceOf(OllamaCallException.class)
        .hasMessageContaining("larger than");
    assertThat(OllamaClient.MAX_JSON_BYTES).isGreaterThanOrEqualTo(16 * 1024 * 1024);
  }

  @Test
  void streamLinesAreSplitAndOverlongLinesRejected() throws Exception {
    BufferedReader r = new BufferedReader(new StringReader("{\"a\":1}\r\n\n{\"b\":2}"));
    assertThat(OllamaClient.readLine(r, 100)).isEqualTo("{\"a\":1}");
    assertThat(OllamaClient.readLine(r, 100)).isEmpty();
    assertThat(OllamaClient.readLine(r, 100)).isEqualTo("{\"b\":2}");
    assertThat(OllamaClient.readLine(r, 100)).isNull();
    BufferedReader endless = new BufferedReader(new StringReader("y".repeat(5000)));
    assertThatThrownBy(() -> OllamaClient.readLine(endless, 1000))
        .isInstanceOf(OllamaCallException.class)
        .hasMessageContaining("longer than allowed");
  }
}
