package com.codementor.progress.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.codementor.shared.Ids;
import com.codementor.shared.LearningActivity;
import com.codementor.shared.LocalUser;
import com.codementor.support.AbstractIntegrationTest;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * P9-01 / P9-02: learning history and study sessions (DATABASE_DESIGN.md §8.7, §8.8; FR-111).
 * Session rules: one open session per learner and project, events within 30 minutes join it, only
 * gaps up to 5 minutes count as active time, and concurrent events never duplicate a session.
 */
class ProgressIT extends AbstractIntegrationTest {

  @Autowired JdbcClient jdbc;
  @Autowired ActivityRecorder recorder;
  @Autowired ApplicationEventPublisher events;

  UUID project;

  @BeforeEach
  void project() {
    project = Ids.newId();
    jdbc.sql(
            "INSERT INTO project (id, name, status, source_type, archive_sha256) VALUES (:id, 'progress-it', 'READY', 'ZIP', repeat('0', 64))")
        .param("id", project)
        .update();
  }

  @AfterEach
  void cleanup() {
    jdbc.sql("DELETE FROM project WHERE id = :id").param("id", project).update();
  }

  @Test
  void onlyOneSessionCanBeOpenPerLearnerAndProject() {
    insertOpenSession();
    assertThatThrownBy(this::insertOpenSession).isInstanceOf(DataIntegrityViolationException.class);
  }

  @Test
  void eventsJoinTheOpenSessionAndOnlyShortGapsCountAsActiveTime() {
    recorder.on(activity(LearningActivity.Type.LESSON_OPENED));
    UUID first = openSession();
    assertThat(intCol("event_count")).isEqualTo(1);
    assertThat(intCol("active_seconds")).isZero();

    shiftLastActivity("2 minutes");
    recorder.on(activity(LearningActivity.Type.HINT_USED));
    assertThat(openSession()).isEqualTo(first);
    assertThat(intCol("event_count")).isEqualTo(2);
    assertThat(intCol("active_seconds")).isBetween(119, 125);

    // 10 minutes idle: still the same session (< 30 min), but the gap is a break, not study time.
    shiftLastActivity("10 minutes");
    recorder.on(activity(LearningActivity.Type.LESSON_COMPLETED));
    assertThat(openSession()).isEqualTo(first);
    assertThat(intCol("event_count")).isEqualTo(3);
    assertThat(intCol("active_seconds")).isBetween(119, 125);

    // 31 minutes idle: the stale session is closed at its last activity and a new one starts.
    shiftLastActivity("31 minutes");
    var lastActivity =
        jdbc.sql("SELECT last_activity_at FROM learning_session WHERE id = :id")
            .param("id", first)
            .query(java.sql.Timestamp.class)
            .single();
    recorder.on(activity(LearningActivity.Type.EXPLANATION_REQUESTED));
    UUID second = openSession();
    assertThat(second).isNotEqualTo(first);
    assertThat(
            jdbc.sql("SELECT ended_at FROM learning_session WHERE id = :id")
                .param("id", first)
                .query(java.sql.Timestamp.class)
                .single())
        .isEqualTo(lastActivity);
    assertThat(count("SELECT count(*) FROM learning_session WHERE project_id = :p")).isEqualTo(2);
    assertThat(
            count(
                "SELECT count(*) FROM learning_event WHERE project_id = :p AND session_id = '"
                    + second
                    + "'"))
        .isEqualTo(1);
    assertThat(count("SELECT count(*) FROM learning_event WHERE project_id = :p")).isEqualTo(4);
  }

  @Test
  void concurrentEventsNeverDuplicateASession() throws Exception {
    int n = 16;
    ExecutorService pool = Executors.newFixedThreadPool(n);
    CountDownLatch start = new CountDownLatch(1);
    try {
      List<Future<?>> done = new ArrayList<>();
      for (int i = 0; i < n; i++)
        done.add(
            pool.submit(() -> {
              start.await();
              recorder.on(activity(LearningActivity.Type.LESSON_OPENED));
              return null;
            }));
      start.countDown();
      for (Future<?> f : done) f.get();
    } finally {
      pool.shutdownNow();
    }
    assertThat(count("SELECT count(*) FROM learning_session WHERE project_id = :p")).isEqualTo(1);
    assertThat(intCol("event_count")).isEqualTo(n);
    assertThat(count("SELECT count(*) FROM learning_event WHERE project_id = :p")).isEqualTo(n);
  }

  @Test
  void eventsPublishedOutsideATransactionAreRecordedWithTheirMetadata() {
    UUID ref = Ids.newId();
    events.publishEvent(
        new LearningActivity(
            LearningActivity.Type.QUIZ_ATTEMPTED,
            project,
            LocalUser.ID,
            null,
            "ATTEMPT",
            ref,
            Map.of("status", "GRADED", "score", 0.75)));
    var row =
        jdbc.sql(
                "SELECT type, ref_type, ref_id, payload->>'score' AS score FROM learning_event WHERE project_id = :p")
            .param("p", project)
            .query()
            .singleRow();
    assertThat(row)
        .containsEntry("type", "QUIZ_ATTEMPTED")
        .containsEntry("ref_type", "ATTEMPT")
        .containsEntry("ref_id", ref)
        .containsEntry("score", "0.75");
  }

  @Test
  void aRecordingFailureNeverReachesTheLearnersAction() {
    LearningActivity orphan =
        new LearningActivity(
            LearningActivity.Type.LESSON_OPENED,
            Ids.newId(), // no such project: the foreign key fails
            LocalUser.ID,
            null,
            "TOPIC",
            Ids.newId(),
            Map.of());
    assertThatCode(() -> events.publishEvent(orphan)).doesNotThrowAnyException();
    // An oversized payload (> 2 KB) is rejected by the database, also without surfacing.
    LearningActivity big =
        new LearningActivity(
            LearningActivity.Type.LESSON_OPENED,
            project,
            LocalUser.ID,
            null,
            "TOPIC",
            Ids.newId(),
            Map.of("x", "y".repeat(3000)));
    assertThatCode(() -> events.publishEvent(big)).doesNotThrowAnyException();
    assertThat(count("SELECT count(*) FROM learning_event WHERE project_id = :p")).isZero();
  }

  @Test
  void deletingTheProjectRemovesItsHistory() {
    recorder.on(activity(LearningActivity.Type.LESSON_OPENED));
    jdbc.sql("DELETE FROM project WHERE id = :id").param("id", project).update();
    assertThat(count("SELECT count(*) FROM learning_event WHERE project_id = :p")).isZero();
    assertThat(count("SELECT count(*) FROM learning_session WHERE project_id = :p")).isZero();
  }

  // ------------------------------------------------------------------------------ helpers

  private LearningActivity activity(LearningActivity.Type type) {
    return new LearningActivity(type, project, LocalUser.ID, null, "TOPIC", Ids.newId(), Map.of());
  }

  private void insertOpenSession() {
    jdbc.sql(
            "INSERT INTO learning_session (id, user_id, project_id, started_at, last_activity_at) VALUES (:id, :u, :p, now(), now())")
        .param("id", Ids.newId())
        .param("u", LocalUser.ID)
        .param("p", project)
        .update();
  }

  private UUID openSession() {
    return jdbc.sql(
            "SELECT id FROM learning_session WHERE project_id = :p AND user_id = :u AND ended_at IS NULL")
        .param("p", project)
        .param("u", LocalUser.ID)
        .query(UUID.class)
        .single();
  }

  private int intCol(String column) {
    return jdbc.sql(
            "SELECT "
                + column
                + " FROM learning_session WHERE project_id = :p AND ended_at IS NULL")
        .param("p", project)
        .query(Integer.class)
        .single();
  }

  /** Moves the open session's clock back, as if the learner had been idle that long. */
  private void shiftLastActivity(String interval) {
    jdbc.sql(
            "UPDATE learning_session SET started_at = least(started_at, now() - cast(:i AS interval)), last_activity_at = now() - cast(:i AS interval) WHERE project_id = :p AND ended_at IS NULL")
        .param("i", interval)
        .param("p", project)
        .update();
  }

  private long count(String sql) {
    return jdbc.sql(sql).param("p", project).query(Long.class).single();
  }
}
