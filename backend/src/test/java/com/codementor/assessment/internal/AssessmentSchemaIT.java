package com.codementor.assessment.internal;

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

/**
 * P8-01 (V066): quiz/attempt/answer constraints — 4 options, one in-progress attempt, upsert key,
 * scores.
 */
class AssessmentSchemaIT extends AbstractFixtureIT {

  @Autowired JdbcClient jdbc;

  @Test
  void constraintsHold() throws Exception {
    UUID project = importFixture("express-todo");
    UUID quiz = UUID.randomUUID();
    jdbc.sql(
            "INSERT INTO quiz (id, project_id, kind, status) VALUES (:id, :p, 'WEAK_AREAS', 'READY')")
        .params(Map.of("id", quiz, "p", project))
        .update();
    // A TOPIC quiz needs a topic.
    assertThatThrownBy(() ->
            jdbc.sql(
                    "INSERT INTO quiz (id, project_id, kind, status) VALUES (:id, :p, 'TOPIC', 'READY')")
                .params(Map.of("id", UUID.randomUUID(), "p", project))
                .update())
        .isInstanceOf(DataIntegrityViolationException.class);
    UUID q = UUID.randomUUID();
    jdbc.sql(
            "INSERT INTO quiz_question (id, quiz_id, position, type, difficulty, prompt, options, expected_answer, explanation) "
                + "VALUES (:id, :q, 0, 'MCQ', 'BEGINNER', 'What?', ARRAY['a','b','c','d'], '{\"correctIndex\":1}', 'Because.')")
        .params(Map.of("id", q, "q", quiz))
        .update();
    assertThatThrownBy(() ->
            jdbc.sql(
                    "INSERT INTO quiz_question (id, quiz_id, position, type, difficulty, prompt, options, expected_answer, explanation) "
                        + "VALUES (:id, :q, 1, 'MCQ', 'BEGINNER', 'What?', ARRAY['a','b','c'], '{}', 'x')")
                .params(Map.of("id", UUID.randomUUID(), "q", quiz))
                .update())
        .isInstanceOf(DataIntegrityViolationException.class);

    UUID attempt = UUID.randomUUID();
    jdbc.sql(
            "INSERT INTO quiz_attempt (id, quiz_id, user_id, status) VALUES (:id, :q, :u, 'IN_PROGRESS')")
        .params(Map.of("id", attempt, "q", quiz, "u", LocalUser.ID))
        .update();
    assertThatThrownBy(() ->
            jdbc.sql(
                    "INSERT INTO quiz_attempt (id, quiz_id, user_id, status) VALUES (:id, :q, :u, 'IN_PROGRESS')")
                .params(Map.of("id", UUID.randomUUID(), "q", quiz, "u", LocalUser.ID))
                .update())
        .isInstanceOf(DataIntegrityViolationException.class);
    jdbc.sql(
            "INSERT INTO quiz_answer (id, attempt_id, question_id, status) VALUES (:id, :a, :q, 'UNANSWERED')")
        .params(Map.of("id", UUID.randomUUID(), "a", attempt, "q", q))
        .update();
    assertThatThrownBy(() ->
            jdbc.sql(
                    "INSERT INTO quiz_answer (id, attempt_id, question_id, status) VALUES (:id, :a, :q, 'UNANSWERED')")
                .params(Map.of("id", UUID.randomUUID(), "a", attempt, "q", q))
                .update())
        .isInstanceOf(DataIntegrityViolationException.class);
    assertThatThrownBy(() ->
            jdbc.sql("UPDATE quiz_answer SET score = 0.7 WHERE attempt_id = :a")
                .param("a", attempt)
                .update())
        .isInstanceOf(DataIntegrityViolationException.class);

    jdbc.sql("DELETE FROM project WHERE id = :p").param("p", project).update();
    assertThat(
            jdbc.sql("SELECT count(*) FROM quiz_answer WHERE attempt_id = :a")
                .param("a", attempt)
                .query(Long.class)
                .single())
        .isZero();
  }
}
