package com.codementor.ai.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.codementor.support.AbstractIntegrationTest;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.simple.JdbcClient;

/** V062 (G5 decision): only the untouched old LESSON_GENERATION default moves to gemma3:4b. */
class LessonRouteMigrationIT extends AbstractIntegrationTest {

  @Autowired JdbcClient jdbc;

  @AfterEach
  void restore() {
    setRoute("gemma3:4b", "qwen3:4b");
  }

  @Test
  void newInstallsDefaultToGemma() {
    assertThat(AiSettings.defaultRoutes().get(com.codementor.ai.TaskType.LESSON_GENERATION).model())
        .isEqualTo("gemma3:4b");
    assertThat(model()).isEqualTo("gemma3:4b");
  }

  @Test
  void theOldDefaultIsSwitchedButAUserChoiceIsKept() throws Exception {
    setRoute("qwen3:4b", "gemma3:4b");
    migrate();
    assertThat(model()).isEqualTo("gemma3:4b");

    setRoute("qwen2.5:7b", "gemma3:4b");
    migrate();
    assertThat(model()).isEqualTo("qwen2.5:7b");
  }

  private void migrate() throws Exception {
    String sql =
        new ClassPathResource("db/migration/V062__lesson_route_default.sql")
            .getContentAsString(StandardCharsets.UTF_8);
    jdbc.sql(sql).update();
  }

  private void setRoute(String model, String fallback) {
    jdbc.sql(
            "UPDATE model_route SET model_name = :m, fallback_model = :f WHERE task_type = 'LESSON_GENERATION'")
        .param("m", model)
        .param("f", fallback)
        .update();
  }

  private String model() {
    return jdbc.sql("SELECT model_name FROM model_route WHERE task_type = 'LESSON_GENERATION'")
        .query(String.class)
        .single();
  }
}
