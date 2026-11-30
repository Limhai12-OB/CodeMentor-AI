package com.codementor.lesson.internal;

import com.codementor.shared.Ids;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** Lesson versions and references (DATABASE_DESIGN.md §7.7–7.8). */
@Repository
class LessonRepository {

  /** A stored lesson version. */
  record Row(
      UUID id,
      UUID topicId,
      int version,
      String status,
      String depth,
      @Nullable String bodyMd,
      LessonSections.@Nullable Sections sections,
      @Nullable String model,
      @Nullable Integer promptVersion,
      @Nullable Integer wordCount,
      Instant createdAt,
      @Nullable Instant completedAt) {}

  /** A reference written with a READY version. */
  record Reference(
      String kind,
      int position,
      @Nullable String evidenceLabel,
      UUID fileId,
      String path,
      int startLine,
      int endLine) {}

  static final int MAX_BODY = 40_000;
  static final int KEEP_SUPERSEDED = 3;
  private static final String COLUMNS =
      "id, topic_id, version, status, depth, body_md, sections::text AS sections, model, prompt_version, word_count, created_at, completed_at";

  private final JdbcClient jdbc;
  private final JsonMapper json;

  LessonRepository(JdbcClient jdbc, JsonMapper json) {
    this.jdbc = jdbc;
    this.json = json;
  }

  Optional<Row> ready(UUID topicId) {
    return jdbc.sql("SELECT " + COLUMNS + " FROM lesson WHERE topic_id = :t AND status = 'READY'")
        .param("t", topicId)
        .query(this::row)
        .optional();
  }

  /** The newest version of any status (for lists: GENERATING / FAILED). */
  Optional<Row> latest(UUID topicId) {
    return jdbc.sql(
            "SELECT " + COLUMNS + " FROM lesson WHERE topic_id = :t ORDER BY version DESC LIMIT 1")
        .param("t", topicId)
        .query(this::row)
        .optional();
  }

  /** Creates the next version as GENERATING; returns its id. */
  UUID startVersion(UUID topicId, String depth, String model, String template, int promptVersion) {
    UUID id = Ids.newId();
    jdbc.sql(
            """
            INSERT INTO lesson (id, topic_id, version, status, depth, model, prompt_template, prompt_version)
            VALUES (:id, :t, (SELECT coalesce(max(version), 0) + 1 FROM lesson WHERE topic_id = :t), 'GENERATING', :d, :m, :pt, :pv)
            """)
        .params(
            Map.of(
                "id",
                id,
                "t",
                topicId,
                "d",
                depth,
                "m",
                model,
                "pt",
                template,
                "pv",
                promptVersion))
        .update();
    return id;
  }

  /**
   * FR-060: the new version becomes READY and the previous READY becomes SUPERSEDED in one
   * transaction; superseded versions beyond the last {@value #KEEP_SUPERSEDED} are pruned.
   */
  @Transactional
  void markReady(
      UUID lessonId,
      UUID topicId,
      String model,
      String body,
      LessonSections.Sections sections,
      int words,
      List<Reference> references) {
    jdbc.sql(
            "UPDATE lesson SET status = 'SUPERSEDED' WHERE topic_id = :t AND status = 'READY' AND id <> :id")
        .param("t", topicId)
        .param("id", lessonId)
        .update();
    jdbc.sql(
            """
            UPDATE lesson SET status = 'READY', body_md = :b, sections = :s::jsonb, model = :m, word_count = :w, completed_at = now()
            WHERE id = :id
            """)
        .param("b", body.length() > MAX_BODY ? body.substring(0, MAX_BODY) : body)
        .param("s", json.writeValueAsString(sections))
        .param("m", model)
        .param("w", words)
        .param("id", lessonId)
        .update();
    int pos = 0;
    for (Reference r : references) {
      jdbc.sql(
              """
              INSERT INTO lesson_reference (id, lesson_id, kind, position, evidence_label, file_id, start_line, end_line)
              VALUES (:id, :l, :k, :p, :e, :f, :a, :b)
              """)
          .param("id", Ids.newId())
          .param("l", lessonId)
          .param("k", r.kind())
          .param("p", pos++)
          .param("e", r.evidenceLabel())
          .param("f", r.fileId())
          .param("a", r.startLine())
          .param("b", r.endLine())
          .update();
    }
    jdbc.sql(
            """
            DELETE FROM lesson WHERE topic_id = :t AND status = 'SUPERSEDED' AND id NOT IN (
              SELECT id FROM lesson WHERE topic_id = :t AND status = 'SUPERSEDED' ORDER BY version DESC LIMIT :keep)
            """)
        .param("t", topicId)
        .param("keep", KEEP_SUPERSEDED)
        .update();
  }

  /** A failed attempt; the previous READY version stays current (FR-060). */
  void markFailed(UUID lessonId) {
    jdbc.sql(
            "UPDATE lesson SET status = 'FAILED', completed_at = now() WHERE id = :id AND status = 'GENERATING'")
        .param("id", lessonId)
        .update();
  }

  List<Reference> references(UUID lessonId) {
    return jdbc.sql(
            """
            SELECT r.kind, r.position, r.evidence_label, r.file_id, f.path, r.start_line, r.end_line
            FROM lesson_reference r JOIN project_file f ON f.id = r.file_id WHERE r.lesson_id = :l ORDER BY r.position
            """)
        .param("l", lessonId)
        .query((rs, n) ->
            new Reference(
                rs.getString(1),
                rs.getInt(2),
                rs.getString(3),
                rs.getObject(4, UUID.class),
                rs.getString(5),
                rs.getInt(6),
                rs.getInt(7)))
        .list();
  }

  private Row row(ResultSet rs, int n) throws SQLException {
    String sections = rs.getString("sections");
    return new Row(
        rs.getObject("id", UUID.class),
        rs.getObject("topic_id", UUID.class),
        rs.getInt("version"),
        rs.getString("status"),
        rs.getString("depth"),
        rs.getString("body_md"),
        sections == null
            ? null
            : json.readValue(sections, new TypeReference<LessonSections.Sections>() {}),
        rs.getString("model"),
        (Integer) rs.getObject("prompt_version"),
        (Integer) rs.getObject("word_count"),
        rs.getTimestamp("created_at").toInstant(),
        rs.getTimestamp("completed_at") == null
            ? null
            : rs.getTimestamp("completed_at").toInstant());
  }
}
