package com.codementor.assessment.internal;

import com.codementor.assessment.GradedAnswers;
import java.sql.Array;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

@Component
class DefaultGradedAnswers implements GradedAnswers {

  private final JdbcClient jdbc;

  DefaultGradedAnswers(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public List<Evidence> evidence(UUID projectId, UUID userId) {
    return jdbc.sql(
            """
            SELECT a.id, a.score, coalesce(a.confidence, 'HIGH') AS confidence,
                   coalesce(e.grader_type = 'LLM', false) AS ai, a.disputed,
                   coalesce(e.created_at, t.submitted_at, a.updated_at) AS graded_at,
                   array(SELECT c.concept_key FROM quiz_question_concept c
                         WHERE c.question_id = a.question_id ORDER BY c.concept_key) AS concepts
            FROM quiz_answer a
            JOIN quiz_attempt t ON t.id = a.attempt_id
            JOIN quiz q ON q.id = t.quiz_id
            LEFT JOIN answer_evaluation e ON e.id = a.final_evaluation_id
            WHERE q.project_id = :p AND t.user_id = :u AND a.status = 'GRADED' AND a.score IS NOT NULL
            ORDER BY graded_at, a.id
            """)
        .param("p", projectId)
        .param("u", userId)
        .query((rs, n) -> {
          Array concepts = rs.getArray("concepts");
          return new Evidence(
              rs.getObject("id", UUID.class),
              concepts == null ? List.of() : List.of((String[]) concepts.getArray()),
              rs.getBigDecimal("score").doubleValue(),
              rs.getString("confidence"),
              rs.getBoolean("ai"),
              rs.getBoolean("disputed"),
              rs.getTimestamp("graded_at").toInstant());
        })
        .list();
  }
}
