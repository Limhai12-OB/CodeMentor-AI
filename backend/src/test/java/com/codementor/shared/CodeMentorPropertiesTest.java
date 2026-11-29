package com.codementor.shared;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

/** P1-04: typed configuration binds valid values and fails fast on invalid ones. */
class CodeMentorPropertiesTest {

  @Configuration(proxyBeanMethods = false)
  @EnableConfigurationProperties(CodeMentorProperties.class)
  static class Config {}

  private final ApplicationContextRunner runner =
      new ApplicationContextRunner()
          .withUserConfiguration(Config.class)
          .withPropertyValues(
              "codementor.data-dir=/tmp/codementor-test",
              "codementor.server.allowed-hosts=localhost,127.0.0.1",
              "codementor.cors.allowed-origins=http://localhost:3000",
              "codementor.jobs.pipeline-concurrency=1",
              "codementor.jobs.heartbeat-seconds=15");

  @Test
  void bindsValidConfiguration() {
    runner.run(context -> {
      assertThat(context).hasNotFailed();
      CodeMentorProperties props = context.getBean(CodeMentorProperties.class);
      assertThat(props.server().allowedHosts()).containsExactly("localhost", "127.0.0.1");
      assertThat(props.jobs().pipelineConcurrency()).isEqualTo(1);
    });
  }

  @Test
  void failsFastWithAClearMessageOnInvalidValues() {
    runner
        .withPropertyValues("codementor.jobs.pipeline-concurrency=0")
        .run(context -> {
          assertThat(context).hasFailed();
          assertThat(context.getStartupFailure())
              .rootCause()
              .hasMessageContaining("codementor.jobs.pipelineConcurrency")
              .hasMessageContaining("must be greater than or equal to 1");
        });
  }

  @Test
  void failsWhenRequiredListsAreEmpty() {
    runner
        .withPropertyValues("codementor.cors.allowed-origins=")
        .run(context -> assertThat(context).hasFailed());
  }
}
