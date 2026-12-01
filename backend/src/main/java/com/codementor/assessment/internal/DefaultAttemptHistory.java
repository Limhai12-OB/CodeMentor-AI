package com.codementor.assessment.internal;

import com.codementor.assessment.AttemptHistory;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

@Component
class DefaultAttemptHistory implements AttemptHistory {

  private final JdbcClient jdbc;

  DefaultAttemptHistory(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public int quizzesTaken(UUID projectId, UUID userId) {
    return jdbc.sql(
            """
            SELECT count(*) FROM quiz_attempt t JOIN quiz q ON q.id = t.quiz_id
            WHERE q.project_id = :p AND t.user_id = :u AND t.submitted_at IS NOT NULL
            """)
        .param("p", projectId)
        .param("u", userId)
        .query(Integer.class)
        .single();
  }

  @Override
  public void deleteAll(UUID projectId, UUID userId) {
    jdbc.sql(
            """
            DELETE FROM quiz_attempt t USING quiz q
            WHERE t.quiz_id = q.id AND q.project_id = :p AND t.user_id = :u
            """)
        .param("p", projectId)
        .param("u", userId)
        .update();
  }
}
