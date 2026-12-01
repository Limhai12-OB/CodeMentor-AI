package com.codementor.progress.internal;

import com.codementor.progress.internal.ProgressWeb.HistoryEntry;
import com.codementor.progress.internal.ProgressWeb.Ref;
import com.codementor.progress.internal.ProgressWeb.SessionView;
import com.codementor.shared.CursorPage;
import com.codementor.shared.Ids;
import com.codementor.shared.LearningActivity;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.core.type.TypeReference;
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

  // ------------------------------------------------------------------------------ reads

  /** History, newest first, cursor-paginated (API_CONTRACTS §2.6, §9). Title is filled later. */
  CursorPage<HistoryEntry> history(
      UUID projectId,
      UUID userId,
      int limit,
      CursorPage.@Nullable Position after,
      @Nullable String type) {
    List<HistoryEntry> rows =
        jdbc.sql(
                "SELECT id, type, ref_type, ref_id, topic_id, session_id, payload::text AS payload, created_at"
                    + " FROM learning_event WHERE project_id = :p AND user_id = :u"
                    + (type == null ? "" : " AND type = :type")
                    + (after == null ? "" : " AND (created_at, id) < (:t, :id)")
                    + " ORDER BY created_at DESC, id DESC LIMIT :n")
            .param("p", projectId)
            .param("u", userId)
            .param("type", type)
            .param("t", after == null ? null : Timestamp.from(after.createdAt()))
            .param("id", after == null ? null : after.id())
            .param("n", limit + 1)
            .query((rs, n) ->
                new HistoryEntry(
                    rs.getObject("id", UUID.class),
                    rs.getString("type"),
                    "",
                    new Ref(rs.getString("ref_type"), rs.getObject("ref_id", UUID.class)),
                    rs.getObject("topic_id", UUID.class),
                    rs.getObject("session_id", UUID.class),
                    json.readValue(
                        rs.getString("payload"), new TypeReference<Map<String, Object>>() {}),
                    rs.getTimestamp("created_at").toInstant()))
            .list();
    String next = null;
    if (rows.size() > limit) {
      HistoryEntry last = rows.get(limit - 1);
      next = new CursorPage.Position(last.createdAt(), last.id()).encode();
      rows = rows.subList(0, limit);
    }
    return new CursorPage<>(rows, next);
  }

  /** Sessions, newest first by start (cursor over started_at, id). */
  CursorPage<SessionView> sessions(
      UUID projectId, UUID userId, int limit, CursorPage.@Nullable Position after) {
    List<SessionView> rows =
        jdbc.sql(
                "SELECT id, started_at, ended_at, active_seconds, event_count FROM learning_session"
                    + " WHERE project_id = :p AND user_id = :u"
                    + (after == null ? "" : " AND (started_at, id) < (:t, :id)")
                    + " ORDER BY started_at DESC, id DESC LIMIT :n")
            .param("p", projectId)
            .param("u", userId)
            .param("t", after == null ? null : Timestamp.from(after.createdAt()))
            .param("id", after == null ? null : after.id())
            .param("n", limit + 1)
            .query((rs, n) -> {
              Timestamp ended = rs.getTimestamp("ended_at");
              return new SessionView(
                  rs.getObject("id", UUID.class),
                  rs.getTimestamp("started_at").toInstant(),
                  ended == null ? null : ended.toInstant(),
                  rs.getInt("active_seconds"),
                  rs.getInt("event_count"));
            })
            .list();
    String next = null;
    if (rows.size() > limit) {
      SessionView last = rows.get(limit - 1);
      next = new CursorPage.Position(last.startedAt(), last.id()).encode();
      rows = rows.subList(0, limit);
    }
    return new CursorPage<>(rows, next);
  }

  Optional<Instant> lastActivity(UUID projectId, UUID userId) {
    return jdbc.sql(
            "SELECT max(created_at) FROM learning_event WHERE project_id = :p AND user_id = :u")
        .param("p", projectId)
        .param("u", userId)
        .query(Timestamp.class)
        .optional()
        .map(Timestamp::toInstant);
  }

  long activeSecondsSince(UUID projectId, UUID userId, Instant since) {
    return jdbc.sql(
            "SELECT coalesce(sum(active_seconds), 0) FROM learning_session"
                + " WHERE project_id = :p AND user_id = :u AND last_activity_at >= :since")
        .param("p", projectId)
        .param("u", userId)
        .param("since", Timestamp.from(since))
        .query(Long.class)
        .single();
  }

  /** Per topic, the latest lesson opening, lesson completion or quiz attempt (staleness). */
  Map<UUID, Instant> lastReviewed(UUID projectId, UUID userId) {
    Map<UUID, Instant> out = new HashMap<>();
    jdbc.sql(
            """
            SELECT topic_id, max(created_at) AS at FROM learning_event
            WHERE project_id = :p AND user_id = :u AND topic_id IS NOT NULL
              AND type IN ('LESSON_OPENED', 'LESSON_COMPLETED', 'QUIZ_ATTEMPTED')
            GROUP BY topic_id
            """)
        .param("p", projectId)
        .param("u", userId)
        .query((rs, n) ->
            out.put(rs.getObject("topic_id", UUID.class), rs.getTimestamp("at").toInstant()))
        .list();
    return out;
  }

  /** FR-118: history, sessions and mastery of the learner in the project. */
  void deleteAll(UUID projectId, UUID userId) {
    for (String table : List.of("learning_event", "learning_session", "concept_mastery"))
      jdbc.sql("DELETE FROM " + table + " WHERE project_id = :p AND user_id = :u")
          .param("p", projectId)
          .param("u", userId)
          .update();
  }

  // ------------------------------------------------------------------------------ dashboard

  /** Latest event time per project for this learner. */
  Map<UUID, Instant> lastActivityByProject(UUID userId) {
    Map<UUID, Instant> out = new HashMap<>();
    jdbc.sql(
            "SELECT project_id, max(created_at) AS at FROM learning_event WHERE user_id = :u GROUP BY project_id")
        .param("u", userId)
        .query((rs, n) ->
            out.put(rs.getObject("project_id", UUID.class), rs.getTimestamp("at").toInstant()))
        .list();
    return out;
  }

  /** Recent lesson openings across projects, newest first: (project, topic). */
  List<UUID[]> recentLessonTopics(UUID userId, int limit) {
    return jdbc.sql(
            """
            SELECT project_id, topic_id FROM learning_event
            WHERE user_id = :u AND type = 'LESSON_OPENED' AND topic_id IS NOT NULL
            ORDER BY created_at DESC, id DESC LIMIT :n
            """)
        .param("u", userId)
        .param("n", limit)
        .query((rs, n) ->
            new UUID[] {
              rs.getObject("project_id", UUID.class), rs.getObject("topic_id", UUID.class)
            })
        .list();
  }

  /** Latest history entries across projects (title filled later), with their project. */
  List<Map.Entry<UUID, HistoryEntry>> recentEvents(UUID userId, int limit) {
    return jdbc.sql(
            """
            SELECT id, project_id, type, ref_type, ref_id, topic_id, session_id, payload::text AS payload, created_at
            FROM learning_event WHERE user_id = :u ORDER BY created_at DESC, id DESC LIMIT :n
            """)
        .param("u", userId)
        .param("n", limit)
        .query((rs, n) ->
            Map.entry(
                rs.getObject("project_id", UUID.class),
                new HistoryEntry(
                    rs.getObject("id", UUID.class),
                    rs.getString("type"),
                    "",
                    new Ref(rs.getString("ref_type"), rs.getObject("ref_id", UUID.class)),
                    rs.getObject("topic_id", UUID.class),
                    rs.getObject("session_id", UUID.class),
                    json.readValue(
                        rs.getString("payload"), new TypeReference<Map<String, Object>>() {}),
                    rs.getTimestamp("created_at").toInstant())))
        .list();
  }
}
