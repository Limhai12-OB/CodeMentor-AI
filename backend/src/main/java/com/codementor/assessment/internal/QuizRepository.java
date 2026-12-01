package com.codementor.assessment.internal;

import com.codementor.shared.Ids;
import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/** Quizzes and their questions (DATABASE_DESIGN.md §8.1–8.3). */
@Repository
class QuizRepository {

  record QuizRow(
      UUID id,
      UUID projectId,
      @Nullable UUID topicId,
      String kind,
      String status,
      int questionCount,
      @Nullable String generatorModel,
      @Nullable String verifierModel,
      @Nullable UUID jobId,
      Instant createdAt) {}

  /** A stored question. Keys/rubric/explanation are server-side only until submission. */
  record QuestionRow(
      UUID id,
      UUID quizId,
      int position,
      String type,
      String difficulty,
      String prompt,
      @Nullable List<String> options,
      String expectedAnswerJson,
      @Nullable String rubricJson,
      @Nullable String hint,
      String explanation,
      @Nullable UUID excerptFileId,
      @Nullable Integer excerptStart,
      @Nullable Integer excerptEnd,
      @Nullable String mutationJson) {}

  /** What a validated, verified question is persisted as. */
  record NewQuestion(
      String type,
      String difficulty,
      String prompt,
      @Nullable List<String> options,
      Map<String, Object> expected,
      @Nullable List<Map<String, Object>> rubric,
      @Nullable String hint,
      String explanation,
      @Nullable UUID excerptFileId,
      @Nullable Integer excerptStart,
      @Nullable Integer excerptEnd,
      @Nullable Map<String, Object> mutation,
      @Nullable Map<String, Object> verification,
      List<String> concepts,
      List<Ref> references) {}

  /** A file range a question is about (excerpt and explanation citations). */
  record Ref(UUID fileId, int startLine, int endLine) {}

  private final JdbcClient jdbc;
  private final JsonMapper json;

  QuizRepository(JdbcClient jdbc, JsonMapper json) {
    this.jdbc = jdbc;
    this.json = json;
  }

  /** A cross-topic quiz on the learner's weak concepts (FR-099): no topic. */
  UUID createWeakAreas(UUID projectId, int count) {
    UUID id = Ids.newId();
    jdbc.sql(
            "INSERT INTO quiz (id, project_id, topic_id, kind, status, question_count) VALUES (:id, :p, NULL, 'WEAK_AREAS', 'GENERATING', :n)")
        .params(Map.of("id", id, "p", projectId, "n", count))
        .update();
    return id;
  }

  UUID create(UUID projectId, UUID topicId, int count) {
    UUID id = Ids.newId();
    jdbc.sql(
            "INSERT INTO quiz (id, project_id, topic_id, kind, status, question_count) VALUES (:id, :p, :t, 'TOPIC', 'GENERATING', :n)")
        .params(Map.of("id", id, "p", projectId, "t", topicId, "n", count))
        .update();
    return id;
  }

  void setJob(UUID quizId, UUID jobId) {
    jdbc.sql("UPDATE quiz SET generation_job_id = :j WHERE id = :q")
        .param("j", jobId)
        .param("q", quizId)
        .update();
  }

  void fail(UUID quizId) {
    jdbc.sql("UPDATE quiz SET status = 'FAILED' WHERE id = :q AND status = 'GENERATING'")
        .param("q", quizId)
        .update();
  }

  @Transactional
  void saveReady(
      UUID quizId,
      String generatorModel,
      @Nullable String verifierModel,
      int promptVersion,
      List<NewQuestion> questions) {
    int pos = 0;
    for (NewQuestion q : questions) {
      UUID qid = Ids.newId();
      jdbc.sql(
              """
              INSERT INTO quiz_question (id, quiz_id, position, type, difficulty, prompt, options, expected_answer, rubric, hint,
                                         explanation, excerpt_file_id, excerpt_start_line, excerpt_end_line, mutation, verification)
              VALUES (:id, :q, :pos, :type, :diff, :prompt, :options, :exp::jsonb, :rubric::jsonb, :hint, :expl, :f, :a, :b,
                      :mut::jsonb, :ver::jsonb)
              """)
          .param("id", qid)
          .param("q", quizId)
          .param("pos", pos++)
          .param("type", q.type())
          .param("diff", q.difficulty())
          .param("prompt", q.prompt())
          .param("options", q.options() == null ? null : q.options().toArray(String[]::new))
          .param("exp", json.writeValueAsString(q.expected()))
          .param("rubric", q.rubric() == null ? null : json.writeValueAsString(q.rubric()))
          .param("hint", q.hint())
          .param("expl", q.explanation())
          .param("f", q.excerptFileId())
          .param("a", q.excerptStart())
          .param("b", q.excerptEnd())
          .param("mut", q.mutation() == null ? null : json.writeValueAsString(q.mutation()))
          .param("ver", q.verification() == null ? null : json.writeValueAsString(q.verification()))
          .update();
      for (String c : q.concepts()) {
        jdbc.sql(
                "INSERT INTO quiz_question_concept (question_id, concept_key) VALUES (:q, :c) ON CONFLICT DO NOTHING")
            .param("q", qid)
            .param("c", c)
            .update();
      }
      for (Ref r : q.references()) {
        jdbc.sql(
                "INSERT INTO quiz_question_reference (id, question_id, file_id, start_line, end_line) VALUES (:id, :q, :f, :a, :b)")
            .param("id", Ids.newId())
            .param("q", qid)
            .param("f", r.fileId())
            .param("a", r.startLine())
            .param("b", r.endLine())
            .update();
      }
    }
    jdbc.sql(
            "UPDATE quiz SET status = 'READY', question_count = :n, generator_model = :g, verifier_model = :v, prompt_version = :pv WHERE id = :q")
        .param("n", questions.size())
        .param("g", generatorModel)
        .param("v", verifierModel)
        .param("pv", promptVersion)
        .param("q", quizId)
        .update();
  }

  Optional<QuizRow> quiz(UUID quizId) {
    return jdbc.sql(
            "SELECT id, project_id, topic_id, kind, status, coalesce(question_count, 0) AS n, generator_model, verifier_model, generation_job_id, created_at FROM quiz WHERE id = :q")
        .param("q", quizId)
        .query(QuizRepository::quizRow)
        .optional();
  }

  List<QuizRow> topicQuizzes(UUID topicId) {
    return jdbc.sql(
            "SELECT id, project_id, topic_id, kind, status, coalesce(question_count, 0) AS n, generator_model, verifier_model, generation_job_id, created_at FROM quiz WHERE topic_id = :t ORDER BY created_at DESC")
        .param("t", topicId)
        .query(QuizRepository::quizRow)
        .list();
  }

  /** Prompts of the topic's last {@code n} quizzes (duplicate check, §4.2). */
  List<String> recentPrompts(UUID topicId, int n) {
    return jdbc.sql(
            """
            SELECT qq.prompt FROM quiz_question qq WHERE qq.quiz_id IN (
              SELECT id FROM quiz WHERE topic_id = :t AND status = 'READY' ORDER BY created_at DESC LIMIT :n)
            """)
        .param("t", topicId)
        .param("n", n)
        .query(String.class)
        .list();
  }

  List<QuestionRow> questions(UUID quizId) {
    return jdbc.sql(
            """
            SELECT id, quiz_id, position, type, difficulty, prompt, options, expected_answer::text AS exp, rubric::text AS rubric, hint, explanation,
                   excerpt_file_id, excerpt_start_line, excerpt_end_line, mutation::text AS mut
            FROM quiz_question WHERE quiz_id = :q ORDER BY position
            """)
        .param("q", quizId)
        .query((rs, n) ->
            new QuestionRow(
                rs.getObject("id", UUID.class),
                rs.getObject("quiz_id", UUID.class),
                rs.getInt("position"),
                rs.getString("type"),
                rs.getString("difficulty"),
                rs.getString("prompt"),
                strings(rs.getArray("options")),
                rs.getString("exp"),
                rs.getString("rubric"),
                rs.getString("hint"),
                rs.getString("explanation"),
                rs.getObject("excerpt_file_id", UUID.class),
                (Integer) rs.getObject("excerpt_start_line"),
                (Integer) rs.getObject("excerpt_end_line"),
                rs.getString("mut")))
        .list();
  }

  record RefRow(UUID questionId, UUID fileId, String path, int startLine, int endLine) {}

  List<RefRow> references(UUID quizId) {
    return jdbc.sql(
            """
            SELECT r.question_id, r.file_id, f.path, r.start_line, r.end_line
            FROM quiz_question_reference r JOIN quiz_question q ON q.id = r.question_id JOIN project_file f ON f.id = r.file_id
            WHERE q.quiz_id = :q ORDER BY q.position, r.start_line
            """)
        .param("q", quizId)
        .query((rs, n) ->
            new RefRow(
                rs.getObject("question_id", UUID.class),
                rs.getObject("file_id", UUID.class),
                rs.getString("path"),
                rs.getInt("start_line"),
                rs.getInt("end_line")))
        .list();
  }

  @Nullable String filePath(UUID fileId) {
    return jdbc.sql("SELECT path FROM project_file WHERE id = :f")
        .param("f", fileId)
        .query(String.class)
        .optional()
        .orElse(null);
  }

  List<String> questionConcepts(UUID questionId) {
    return jdbc.sql(
            "SELECT concept_key FROM quiz_question_concept WHERE question_id = :q ORDER BY concept_key")
        .param("q", questionId)
        .query(String.class)
        .list();
  }

  /** Attempts per quiz and their best score (summaries). */
  Map<String, Object> attemptStats(UUID quizId) {
    return jdbc.sql(
            "SELECT count(*) AS attempts, max(score) AS best FROM quiz_attempt WHERE quiz_id = :q AND status <> 'IN_PROGRESS'")
        .param("q", quizId)
        .query((rs, n) -> {
          java.util.HashMap<String, Object> m = new java.util.HashMap<>();
          m.put("attempts", rs.getInt("attempts"));
          m.put("best", rs.getBigDecimal("best"));
          return (Map<String, Object>) m;
        })
        .single();
  }

  private static QuizRow quizRow(ResultSet rs, int n) throws SQLException {
    return new QuizRow(
        rs.getObject("id", UUID.class),
        rs.getObject("project_id", UUID.class),
        rs.getObject("topic_id", UUID.class),
        rs.getString("kind"),
        rs.getString("status"),
        rs.getInt("n"),
        rs.getString("generator_model"),
        rs.getString("verifier_model"),
        rs.getObject("generation_job_id", UUID.class),
        rs.getTimestamp("created_at").toInstant());
  }

  private static @Nullable List<String> strings(@Nullable Array a) throws SQLException {
    return a == null ? null : Arrays.asList((String[]) a.getArray());
  }
}
