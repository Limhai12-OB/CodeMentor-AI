package com.codementor.explanation.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.codementor.shared.LocalUser;
import com.codementor.support.AbstractFixtureIT;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;

/** P6-01 (V063): explanation cache and chat tables — constraints, cache key, cascades. */
class ExplanationSchemaIT extends AbstractFixtureIT {

  @Autowired JdbcClient jdbc;

  @Test
  void cacheKeyIsUniqueConstraintsHoldAndRowsGoWithTheProject() throws Exception {
    UUID project = importFixture("spring-petshop");
    insertExplanation(project, "symbol:com.acme.Pet", "BEGINNER", "a".repeat(64));
    // Same key parts → rejected (generation upserts instead of duplicating).
    assertThatThrownBy(
            () -> insertExplanation(project, "symbol:com.acme.Pet", "BEGINNER", "a".repeat(64)))
        .isInstanceOf(DataIntegrityViolationException.class);
    // Another depth or content hash is another cache entry.
    insertExplanation(project, "symbol:com.acme.Pet", "ADVANCED", "a".repeat(64));
    insertExplanation(project, "symbol:com.acme.Pet", "BEGINNER", "b".repeat(64));
    assertThatThrownBy(() -> insertExplanation(project, "x", "EXPERT", "c".repeat(64)))
        .isInstanceOf(DataIntegrityViolationException.class);

    jdbc.sql(
            "INSERT INTO chat_message (id, project_id, user_id, role, content, outcome) VALUES (:id, :p, :u, 'ASSISTANT', 'Hi', 'OK')")
        .params(Map.of("id", UUID.randomUUID(), "p", project, "u", LocalUser.ID))
        .update();
    assertThatThrownBy(() ->
            jdbc.sql(
                    "INSERT INTO chat_message (id, project_id, user_id, role, content) VALUES (:id, :p, :u, 'SYSTEM', 'x')")
                .params(Map.of("id", UUID.randomUUID(), "p", project, "u", LocalUser.ID))
                .update())
        .isInstanceOf(DataIntegrityViolationException.class);

    jdbc.sql("DELETE FROM project WHERE id = :p").param("p", project).update();
    assertThat(count("explanation", project)).isZero();
    assertThat(count("chat_message", project)).isZero();
  }

  private void insertExplanation(UUID project, String key, String depth, String sha) {
    jdbc.sql(
            """
            INSERT INTO explanation (id, project_id, kind, target_type, target_key, depth, content_sha256,
                                     model, prompt_template, prompt_version, body_md)
            VALUES (:id, :p, 'EXPLANATION', 'SYMBOL', :k, :d, :sha, 'gemma3:4b', 'explanation.symbol', 1, 'Body')
            """)
        .params(Map.of("id", UUID.randomUUID(), "p", project, "k", key, "d", depth, "sha", sha))
        .update();
  }

  private long count(String table, UUID project) {
    return jdbc.sql("SELECT count(*) FROM " + table + " WHERE project_id = :p")
        .param("p", project)
        .query(Long.class)
        .single();
  }
}
