package com.codementor.assessment.internal;

import com.codementor.learning.PracticeStates;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Practice state for the topic view (learning's PracticeStates SPI). */
@Component
class DefaultPracticeStates implements PracticeStates {

  private final JdbcClient jdbc;

  DefaultPracticeStates(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public int quizCount(UUID topicId) {
    return jdbc.sql("SELECT count(*) FROM quiz WHERE topic_id = :t AND status = 'READY'")
        .param("t", topicId)
        .query(Integer.class)
        .single();
  }
}
