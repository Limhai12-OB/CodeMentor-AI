package com.codementor.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.codementor.support.AbstractIntegrationTest;
import com.codementor.support.EgressGuard;
import java.net.InetAddress;
import java.net.UnknownHostException;
import org.junit.jupiter.api.Test;

/**
 * AC-AI-07 (privacy): the integration suite runs every core flow (ZIP import, analysis, indexing,
 * explanations, chat, paths, lessons, quizzes, grading, progress) with only loopback services. The
 * {@link EgressGuard} resolver makes any attempt to resolve a non-local host name fail the test
 * that made it; this test checks the guard is active and that nothing was refused so far.
 */
class EgressIT extends AbstractIntegrationTest {

  @Test
  void theEgressGuardIsActiveAndNothingLeftThisComputer_AC_AI_07() throws Exception {
    assertThatThrownBy(() -> InetAddress.getByName("api.github.com"))
        .isInstanceOf(UnknownHostException.class)
        .hasMessageContaining("Egress guard");
    EgressGuard.REFUSED.remove("api.github.com");
    assertThat(InetAddress.getByName("localhost").isLoopbackAddress()).isTrue();
    assertThat(EgressGuard.allowed("host.docker.internal")).isTrue();
    assertThat(EgressGuard.allowed("ollama.com")).isFalse();
    assertThat(EgressGuard.REFUSED)
        .as("non-local host names the application tried to resolve")
        .isEmpty();
  }
}
