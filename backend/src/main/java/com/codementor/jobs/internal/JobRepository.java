package com.codementor.jobs.internal;

import com.codementor.jobs.JobStatus;
import com.codementor.jobs.JobType;
import com.codementor.shared.CursorPage;
import com.codementor.shared.Ids;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** JDBC access to {@code job} and {@code job_event} (JSONB columns need explicit casts). */
@Repository
class JobRepository {

  private static final TypeReference<Map<String, Long>> LONG_MAP = new TypeReference<>() {};
  private static final TypeReference<Map<String, Object>> OBJECT_MAP = new TypeReference<>() {};
  private static final String COLUMNS =
      "id, project_id, type, status, stage, progress, counters, stage_timings, message,"
          + " error_code, error_detail, error_hint, cancel_requested, params, resume_state, result_type,"
          + " result_id, created_at, started_at, updated_at, finished_at";

  private final JdbcClient jdbc;
  private final JsonMapper json;

  JobRepository(JdbcClient jdbc, JsonMapper json) {
    this.jdbc = jdbc;
    this.json = json;
  }

  JobRow insert(JobType type, UUID projectId, Map<String, Object> params) {
    UUID id = Ids.newId();
    jdbc.sql(
            """
            INSERT INTO job (id, project_id, type, status, params, created_at, updated_at)
            VALUES (:id, :projectId, :type, 'QUEUED', CAST(:params AS jsonb), now(), now())
            """)
        .param("id", id)
        .param("projectId", projectId)
        .param("type", type.name())
        .param("params", json.writeValueAsString(params))
        .update();
    return findById(id).orElseThrow();
  }

  Optional<JobRow> findById(UUID id) {
    return jdbc.sql("SELECT " + COLUMNS + " FROM job WHERE id = :id")
        .param("id", id)
        .query(this::map)
        .optional();
  }

  List<JobRow> list(boolean activeOnly, UUID projectId) {
    String sql =
        "SELECT "
            + COLUMNS
            + " FROM job WHERE (CAST(:projectId AS uuid) IS NULL OR project_id = :projectId)"
            + (activeOnly ? " AND status IN ('QUEUED','RUNNING','CANCELLING')" : "")
            + " ORDER BY created_at DESC LIMIT 100";
    return jdbc.sql(sql).param("projectId", projectId).query(this::map).list();
  }

  void markRunning(UUID id) {
    jdbc.sql(
            """
            UPDATE job SET status = 'RUNNING', started_at = COALESCE(started_at, now()),
              finished_at = NULL, error_code = NULL, error_detail = NULL, error_hint = NULL, updated_at = now()
            WHERE id = :id
            """)
        .param("id", id)
        .update();
  }

  /**
   * Persists in-flight progress. Doesn't touch status (cancellation may change it concurrently).
   */
  void saveProgress(RunningJob s) {
    jdbc.sql(
            """
            UPDATE job SET stage = :stage, progress = :progress, counters = CAST(:counters AS jsonb),
              stage_timings = CAST(:timings AS jsonb), message = :message,
              resume_state = CAST(:resume AS jsonb), result_type = :resultType,
              result_id = :resultId, updated_at = now()
            WHERE id = :id
            """)
        .param("id", s.jobId())
        .param("stage", s.stage())
        .param("progress", s.progress())
        .param("counters", json.writeValueAsString(s.counters()))
        .param("timings", json.writeValueAsString(s.stageTimings()))
        .param("message", s.message())
        .param(
            "resume",
            s.currentResumeState() == null ? null : json.writeValueAsString(s.currentResumeState()))
        .param("resultType", s.resultType())
        .param("resultId", s.resultId())
        .update();
  }

  void finish(UUID id, JobStatus status, String errorCode, String errorDetail, String errorHint) {
    jdbc.sql(
            """
            UPDATE job SET status = :status, error_code = :errorCode, error_detail = :errorDetail, error_hint = :errorHint,
              finished_at = now(), updated_at = now()
            WHERE id = :id
            """)
        .param("id", id)
        .param("status", status.name())
        .param("errorCode", errorCode)
        .param("errorDetail", errorDetail)
        .param("errorHint", errorHint)
        .update();
  }

  /** QUEUED → CANCELLED, RUNNING → CANCELLING. Returns rows changed. */
  int requestCancel(UUID id) {
    return jdbc.sql(
            """
            UPDATE job SET cancel_requested = true, updated_at = now(),
              status = CASE status WHEN 'QUEUED' THEN 'CANCELLED' WHEN 'RUNNING' THEN 'CANCELLING'
                                   ELSE status END,
              finished_at = CASE status WHEN 'QUEUED' THEN now() ELSE finished_at END
            WHERE id = :id AND status IN ('QUEUED', 'RUNNING')
            """)
        .param("id", id)
        .update();
  }

  boolean isCancelRequested(UUID id) {
    return jdbc.sql("SELECT cancel_requested FROM job WHERE id = :id")
        .param("id", id)
        .query(Boolean.class)
        .optional()
        .orElse(false);
  }

  /** INTERRUPTED/FAILED → QUEUED for resume. Returns rows changed. */
  int requeue(UUID id) {
    return jdbc.sql(
            """
            UPDATE job SET status = 'QUEUED', cancel_requested = false, finished_at = NULL,
              updated_at = now()
            WHERE id = :id AND status IN ('INTERRUPTED', 'FAILED')
            """)
        .param("id", id)
        .update();
  }

  /** Startup recovery: jobs that were in flight when the process stopped. */
  int markInterrupted() {
    return jdbc.sql(
            """
            UPDATE job SET status = 'INTERRUPTED', updated_at = now(), finished_at = now()
            WHERE status IN ('QUEUED', 'RUNNING', 'CANCELLING')
            """)
        .update();
  }

  void appendEvent(UUID jobId, String level, String stage, String message) {
    jdbc.sql(
            """
            INSERT INTO job_event (id, job_id, level, stage, message, created_at)
            VALUES (:id, :jobId, :level, :stage, :message, now())
            """)
        .param("id", Ids.newId())
        .param("jobId", jobId)
        .param("level", level)
        .param("stage", stage)
        .param("message", message.length() > 500 ? message.substring(0, 500) : message)
        .update();
  }

  CursorPage<JobLogEntry> events(UUID jobId, int limit, CursorPage.Position after) {
    List<JobLogEntry> rows =
        jdbc.sql(
                """
                SELECT id, level, stage, message, created_at FROM job_event
                WHERE job_id = :jobId
                  AND (CAST(:afterTs AS timestamptz) IS NULL OR (created_at, id) < (CAST(:afterTs AS timestamptz), CAST(:afterId AS uuid)))
                ORDER BY created_at DESC, id DESC LIMIT :limit
                """)
            .param("jobId", jobId)
            .param("afterTs", after == null ? null : Timestamp.from(after.createdAt()))
            .param("afterId", after == null ? null : after.id())
            .param("limit", limit + 1)
            .query((rs, n) ->
                new JobLogEntry(
                    rs.getObject("id", UUID.class),
                    rs.getString("level"),
                    rs.getString("stage"),
                    rs.getString("message"),
                    instant(rs, "created_at")))
            .list();
    String next = null;
    if (rows.size() > limit) {
      JobLogEntry last = rows.get(limit - 1);
      next = new CursorPage.Position(last.createdAt(), last.id()).encode();
      rows = rows.subList(0, limit);
    }
    return new CursorPage<>(rows, next);
  }

  private JobRow map(ResultSet rs, int rowNum) throws SQLException {
    return new JobRow(
        rs.getObject("id", UUID.class),
        rs.getObject("project_id", UUID.class),
        JobType.valueOf(rs.getString("type")),
        JobStatus.valueOf(rs.getString("status")),
        rs.getString("stage"),
        rs.getObject("progress") == null ? null : rs.getDouble("progress"),
        readLongMap(rs.getString("counters")),
        readLongMap(rs.getString("stage_timings")),
        rs.getString("message"),
        rs.getString("error_code"),
        rs.getString("error_detail"),
        rs.getString("error_hint"),
        rs.getBoolean("cancel_requested"),
        readObjectMap(rs.getString("params")),
        readObjectMap(rs.getString("resume_state")),
        rs.getString("result_type"),
        rs.getObject("result_id", UUID.class),
        instant(rs, "created_at"),
        instant(rs, "started_at"),
        instant(rs, "updated_at"),
        instant(rs, "finished_at"));
  }

  private Map<String, Long> readLongMap(String value) {
    return value == null ? Map.of() : json.readValue(value, LONG_MAP);
  }

  private Map<String, Object> readObjectMap(String value) {
    return value == null ? Map.of() : json.readValue(value, OBJECT_MAP);
  }

  private static Instant instant(ResultSet rs, String column) throws SQLException {
    Timestamp ts = rs.getTimestamp(column);
    return ts == null ? null : ts.toInstant();
  }
}
