package com.codementor.ai.internal;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** P10-10: in Docker, a stored local Ollama address is reached through host.docker.internal. */
class LoopbackAliasTest {

  static final String ALIAS = "host.docker.internal";

  @Test
  void localAddressesAreRedirectedToTheAlias() {
    assertThat(OllamaClient.aliased("http://localhost:11434", ALIAS))
        .isEqualTo("http://host.docker.internal:11434");
    assertThat(OllamaClient.aliased("http://127.0.0.1:11434/", ALIAS))
        .isEqualTo("http://host.docker.internal:11434/");
    assertThat(OllamaClient.aliased("http://[::1]:11434", ALIAS))
        .isEqualTo("http://host.docker.internal:11434");
    assertThat(OllamaClient.aliased("https://localhost", ALIAS))
        .isEqualTo("https://host.docker.internal");
  }

  @Test
  void otherAddressesAndAnUnsetAliasAreLeftAlone() {
    assertThat(OllamaClient.aliased("http://192.168.1.20:11434", ALIAS))
        .isEqualTo("http://192.168.1.20:11434");
    assertThat(OllamaClient.aliased("http://localhost.example.com:11434", ALIAS))
        .isEqualTo("http://localhost.example.com:11434");
    assertThat(OllamaClient.aliased("http://localhost:11434", null))
        .isEqualTo("http://localhost:11434");
    assertThat(OllamaClient.aliased("http://localhost:11434", ""))
        .isEqualTo("http://localhost:11434");
  }
}
