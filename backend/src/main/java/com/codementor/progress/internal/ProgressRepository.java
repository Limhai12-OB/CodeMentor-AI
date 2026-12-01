package com.codementor.progress.internal;

import com.codementor.shared.Ids;
import com.codementor.shared.LearningActivity;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.json.JsonMapper;

/** Learning sessions and history (DATABASE_DESIGN.md §8.7, §8.8). */
@Repository
class ProgressRepository {

  /** An idle gap longer than this ends the session (§8.7). */
  static final int SESSION_TIMEOUT_MINUTES = 30;

  /** Gaps up to this many seconds count as active time; longer gaps count as a break (§8.7). */
  static final int ACTIVE_GAP_SECONDS = 300;

  private final JdbcClient jdbc;
  private final JsonMapper json;

  ProgressRepository(JdbcClient jdbc, JsonMapper json) {
    this.jdbc = jdbc;
    this.json = json;
  }

  /**
   * Adds one event to the learner's open session, or starts a new one (§8.7). The update is one
   * statement, and a concurrent insert is caught by the one-open-session index, so sessions are
   * never duplicated.
   */
  UUID touchSession(UUID userId, UUID projectId) {
    Optional<UUID> open = extendOpen(userId, projectId);
    if (open.isPresent()) return open.get();
    // Close only a session that is really stale: one opened a moment ago by a concurrent event
    // (not yet visible to extendOpen) must stay open, and the insert below then joins it.
    jdbc.sql(
            """
            UPDATE learning_session SET ended_at = last_activity_at
            WHERE user_id = :u AND project_id = :p AND ended_at IS NULL
              AND last_activity_at <= now() - make_interval(mins => :timeout)
            """)
        .param("u", userId)
        .param("p", projectId)
        .param("timeout", SESSION_TIMEOUT_MINUTES)
        .update();
    Optional<UUID> created =
        jdbc.sql(
                """
                INSERT INTO learning_session (id, user_id, project_id, started_at, last_activity_at, event_count)
                VALUES (:id, :u, :p, now(), now(), 1)
                ON CONFLICT (user_id, project_id) WHERE ended_at IS NULL DO NOTHING
                RETURNING id
                """)
            .param("id", Ids.newId())
            .param("u", userId)
            .param("p", projectId)
            .query(UUID.class)
            .optional();
    // Lost a race with another event: that session is open and recent, so join it.
    return created.orElseGet(() -> extendOpen(userId, projectId).orElseThrow());
  }

  private Optional<UUID> extendOpen(UUID userId, UUID projectId) {
    return jdbc.sql(
            """
            UPDATE learning_session SET
              active_seconds = active_seconds + CASE
                WHEN now() - last_activity_at <= make_interval(secs => :gap)
                THEN greatest(0, extract(epoch FROM now() - last_activity_at))::int ELSE 0 END,
              last_activity_at = now(),
              event_count = event_count + 1
            WHERE user_id = :u AND project_id = :p AND ended_at IS NULL
              AND last_activity_at > now() - make_interval(mins => :timeout)
            RETURNING id
            """)
        .param("u", userId)
        .param("p", projectId)
        .param("gap", ACTIVE_GAP_SECONDS)
        .param("timeout", SESSION_TIMEOUT_MINUTES)
        .query(UUID.class)
        .optional();
  }

  void insertEvent(LearningActivity a, UUID sessionId) {
    jdbc.sql(
            """
            INSERT INTO learning_event (id, project_id, user_id, session_id, type, ref_type, ref_id, topic_id, payload)
            VALUES (:id, :p, :u, :s, :type, :refType, :refId, :t, cast(:payload AS jsonb))
            """)
        .param("id", Ids.newId())
        .param("p", a.projectId())
        .param("u", a.userId())
        .param("s", sessionId)
        .param("type", a.type().name())
        .param("refType", a.refType())
        .param("refId", a.refId())
        .param("t", a.topicId())
        .param("payload", json.writeValueAsString(a.payload()))
        .update();
  }
}
