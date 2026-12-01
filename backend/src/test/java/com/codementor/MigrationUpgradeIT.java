package com.codementor;

import static org.assertj.core.api.Assertions.assertThat;

import com.codementor.support.AbstractIntegrationTest;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * P10-12: an install created by v0.1.0-alpha (schema V064) upgrades to the current schema with its
 * data intact. Uses its own database in the test container, so the shared test database and the
 * owner's development database are never touched.
 */
class MigrationUpgradeIT extends AbstractIntegrationTest {

  static final String DB = "upgrade_" + Long.toHexString(System.nanoTime());
  static final UUID USER = UUID.fromString("00000000-0000-7000-8000-000000000001");

  @Autowired JdbcClient jdbc;

  @AfterEach
  void dropDatabase() {
    jdbc.sql("DROP DATABASE IF EXISTS " + DB + " WITH (FORCE)").update();
  }

  @Test
  void anAlphaInstallUpgradesWithItsDataIntact() throws Exception {
    String baseUrl = environment.getProperty("spring.datasource.url");
    assertThat(baseUrl).doesNotContain("localhost:5432");
    jdbc.sql("CREATE DATABASE " + DB).update();
    String url = baseUrl.replaceFirst("/[^/?]+(\\?|$)", "/" + DB + "$1");
    String user = environment.getProperty("spring.datasource.username");
    String password = environment.getProperty("spring.datasource.password");

    // 1. The v0.1.0-alpha schema.
    flyway(url, user, password, "064").migrate();

    // 2. Data an alpha user would have.
    UUID project = UUID.randomUUID();
    UUID path = UUID.randomUUID();
    UUID module = UUID.randomUUID();
    UUID topic = UUID.randomUUID();
    try (Connection c = DriverManager.getConnection(url, user, password);
        Statement s = c.createStatement()) {
      s.execute(
          "INSERT INTO project (id, name, status, source_type, archive_sha256) VALUES ('"
              + project
              + "', 'alpha-project', 'READY', 'ZIP', repeat('a', 64))");
      s.execute(
          "INSERT INTO learning_path (id, project_id, user_id, status, profile_snapshot, activated_at) VALUES ('"
              + path
              + "', '"
              + project
              + "', '"
              + USER
              + "', 'ACTIVE', '{}', now())");
      s.execute(
          "INSERT INTO learning_module (id, path_id, position, title) VALUES ('"
              + module
              + "', '"
              + path
              + "', 0, 'Persistence')");
      s.execute(
          "INSERT INTO topic (id, module_id, path_id, position, title, objectives, difficulty, est_minutes, primary_concept_key) VALUES ('"
              + topic
              + "', '"
              + module
              + "', '"
              + path
              + "', 0, 'Transactions', ARRAY['Explain transactions'], 'INTERMEDIATE', 15, 'spring.tx')");
      s.execute(
          "INSERT INTO topic_progress (topic_id, user_id, status, source, completed_at) VALUES ('"
              + topic
              + "', '"
              + USER
              + "', 'COMPLETED', 'MANUAL', now())");
      // The old quiz default (V067 moves it) and a route the user chose (V067 must keep it).
      s.execute(
          "INSERT INTO model_route (task_type, model_name, fallback_model) VALUES ('QUIZ_GENERATION', 'qwen3:4b', 'qwen2.5:7b')");
      s.execute(
          "INSERT INTO model_route (task_type, model_name, fallback_model) VALUES ('TUTOR_CHAT', 'llama3.2:3b', 'qwen3:4b')");
    }

    // 3. Upgrade to the current schema.
    var result = flyway(url, user, password, null).migrate();
    assertThat(result.success).isTrue();
    assertThat(result.migrationsExecuted).isPositive();

    try (Connection c = DriverManager.getConnection(url, user, password);
        Statement s = c.createStatement()) {
      assertThat(single(s, "SELECT name FROM project WHERE id = '" + project + "'"))
          .isEqualTo("alpha-project");
      assertThat(single(s, "SELECT status FROM learning_path WHERE id = '" + path + "'"))
          .isEqualTo("ACTIVE");
      assertThat(single(s, "SELECT status FROM topic_progress WHERE topic_id = '" + topic + "'"))
          .isEqualTo("COMPLETED");
      assertThat(
              single(s, "SELECT model_name FROM model_route WHERE task_type = 'QUIZ_GENERATION'"))
          .isEqualTo("gemma3:4b");
      assertThat(single(s, "SELECT model_name FROM model_route WHERE task_type = 'TUTOR_CHAT'"))
          .isEqualTo("llama3.2:3b");
      // The new tables exist and start empty; history begins with the upgrade.
      for (String table :
          new String[] {"lesson", "quiz", "quiz_attempt", "learning_event", "concept_mastery"})
        assertThat(single(s, "SELECT count(*)::text FROM " + table)).as(table).isEqualTo("0");
    }
    // Nothing is left pending, and running again is a no-op.
    assertThat(flyway(url, user, password, null).info().pending()).isEmpty();
    assertThat(flyway(url, user, password, null).migrate().migrationsExecuted).isZero();
  }

  private static Flyway flyway(String url, String user, String password, String target) {
    var config =
        Flyway.configure()
            .dataSource(url, user, password)
            .locations("classpath:db/migration")
            .validateOnMigrate(true);
    if (target != null) config.target(target);
    return config.load();
  }

  private static String single(Statement s, String sql) throws Exception {
    try (ResultSet rs = s.executeQuery(sql)) {
      assertThat(rs.next()).as(sql).isTrue();
      return rs.getString(1);
    }
  }
}
