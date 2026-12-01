package com.codementor.assessment.internal;

import com.codementor.shared.Ids;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/** Attempts, answers and evaluations (DATABASE_DESIGN.md §8.4–8.6). */
@Repository
class AttemptRepository {

  record AttemptRow(
      UUID id,
      UUID quizId,
      UUID userId,
      String status,
      @Nullable Integer objectiveCorrect,
      @Nullable Integer objectiveTotal,
      @Nullable BigDecimal score,
      Instant startedAt,
      @Nullable Instant submittedAt,
      @Nullable Instant gradedAt,
      @Nullable UUID gradingJobId) {}

  record AnswerRow(
      UUID id,
      UUID attemptId,
      UUID questionId,
      @Nullable String answerJson,
      boolean hintUsed,
      String status,
      @Nullable BigDecimal score,
      @Nullable String confidence,
      @Nullable UUID finalEvaluationId,
      boolean disputed,
      @Nullable String disputeReason) {}

  record EvaluationRow(
      UUID id,
      UUID answerId,
      String graderType,
      @Nullable String model,
      boolean secondOpinion,
      String outcome,
      @Nullable String criteriaJson,
      @Nullable BigDecimal rawScore,
      @Nullable BigDecimal discreteScore,
      @Nullable String feedbackJson,
      @Nullable String misconception,
      Instant createdAt) {}

  /** A new evaluation row (every grading run adds one; re-evaluation never overwrites). */
  record NewEvaluation(
      String graderType,
      @Nullable String model,
      @Nullable Integer promptVersion,
      @Nullable Integer seed,
      boolean secondOpinion,
      String outcome,
      @Nullable String criteriaJson,
      @Nullable Double raw,
      @Nullable Double score,
      @Nullable String feedbackJson,
      @Nullable String misconception) {}

  private final JdbcClient jdbc;

  AttemptRepository(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  private static final String ATTEMPT_COLUMNS =
      "id, quiz_id, user_id, status, objective_correct, objective_total, score, started_at, submitted_at, graded_at, grading_job_id";

  Optional<AttemptRow> inProgress(UUID quizId, UUID userId) {
    return jdbc.sql(
            "SELECT "
                + ATTEMPT_COLUMNS
                + " FROM quiz_attempt WHERE quiz_id = :q AND user_id = :u AND status = 'IN_PROGRESS'")
        .param("q", quizId)
        .param("u", userId)
        .query(AttemptRepository::attempt)
        .optional();
  }

  /**
   * Creates an attempt with one UNANSWERED row per question, or returns empty if another request
   * created the in-progress attempt first (unique partial index).
   */
  @Transactional
  Optional<UUID> create(UUID quizId, UUID userId, List<UUID> questionIds) {
    UUID id = Ids.newId();
    int inserted =
        jdbc.sql(
                """
                INSERT INTO quiz_attempt (id, quiz_id, user_id, status) VALUES (:id, :q, :u, 'IN_PROGRESS')
                ON CONFLICT (quiz_id, user_id) WHERE status = 'IN_PROGRESS' DO NOTHING
                """)
            .param("id", id)
            .param("q", quizId)
            .param("u", userId)
            .update();
    if (inserted == 0) return Optional.empty();
    for (UUID q : questionIds) {
      jdbc.sql(
              "INSERT INTO quiz_answer (id, attempt_id, question_id, status) VALUES (:id, :a, :q, 'UNANSWERED')")
          .param("id", Ids.newId())
          .param("a", id)
          .param("q", q)
          .update();
    }
    return Optional.of(id);
  }

  Optional<AttemptRow> attempt(UUID attemptId) {
    return jdbc.sql("SELECT " + ATTEMPT_COLUMNS + " FROM quiz_attempt WHERE id = :a")
        .param("a", attemptId)
        .query(AttemptRepository::attempt)
        .optional();
  }

  /** Locks the attempt row for a state change (submit, grading). */
  Optional<AttemptRow> lock(UUID attemptId) {
    return jdbc.sql("SELECT " + ATTEMPT_COLUMNS + " FROM quiz_attempt WHERE id = :a FOR UPDATE")
        .param("a", attemptId)
        .query(AttemptRepository::attempt)
        .optional();
  }

  List<AttemptRow> quizAttempts(UUID quizId, UUID userId) {
    return jdbc.sql(
            "SELECT "
                + ATTEMPT_COLUMNS
                + " FROM quiz_attempt WHERE quiz_id = :q AND user_id = :u ORDER BY started_at DESC")
        .param("q", quizId)
        .param("u", userId)
        .query(AttemptRepository::attempt)
        .list();
  }

  List<AnswerRow> answers(UUID attemptId) {
    return jdbc.sql(
            """
            SELECT a.id, a.attempt_id, a.question_id, a.answer::text AS answer, a.hint_used, a.status, a.score, a.confidence,
                   a.final_evaluation_id, a.disputed, a.dispute_reason
            FROM quiz_answer a JOIN quiz_question q ON q.id = a.question_id
            WHERE a.attempt_id = :a ORDER BY q.position
            """)
        .param("a", attemptId)
        .query((rs, n) ->
            new AnswerRow(
                rs.getObject("id", UUID.class),
                rs.getObject("attempt_id", UUID.class),
                rs.getObject("question_id", UUID.class),
                rs.getString("answer"),
                rs.getBoolean("hint_used"),
                rs.getString("status"),
                rs.getBigDecimal("score"),
                rs.getString("confidence"),
                rs.getObject("final_evaluation_id", UUID.class),
                rs.getBoolean("disputed"),
                rs.getString("dispute_reason")))
        .list();
  }

  /**
   * Upsert of the learner's answer (one row per attempt and question, created with the attempt).
   */
  int saveAnswer(UUID attemptId, UUID questionId, String answerJson) {
    return jdbc.sql(
            "UPDATE quiz_answer SET answer = :ans::jsonb, updated_at = now() WHERE attempt_id = :a AND question_id = :q")
        .param("ans", answerJson)
        .param("a", attemptId)
        .param("q", questionId)
        .update();
  }

  int markHintUsed(UUID attemptId, UUID questionId) {
    return jdbc.sql(
            "UPDATE quiz_answer SET hint_used = true, updated_at = now() WHERE attempt_id = :a AND question_id = :q AND NOT hint_used")
        .param("a", attemptId)
        .param("q", questionId)
        .update();
  }

  UUID addEvaluation(UUID answerId, NewEvaluation e) {
    UUID id = Ids.newId();
    jdbc.sql(
            """
            INSERT INTO answer_evaluation (id, answer_id, grader_type, model, prompt_version, seed, is_second_opinion, outcome,
                                           criteria, raw_score, discrete_score, feedback, misconception)
            VALUES (:id, :a, :g, :m, :pv, :seed, :second, :outcome, :criteria::jsonb, :raw, :score, :feedback::jsonb, :mis)
            """)
        .param("id", id)
        .param("a", answerId)
        .param("g", e.graderType())
        .param("m", e.model())
        .param("pv", e.promptVersion())
        .param("seed", e.seed())
        .param("second", e.secondOpinion())
        .param("outcome", e.outcome())
        .param("criteria", e.criteriaJson())
        .param("raw", e.raw() == null ? null : BigDecimal.valueOf(e.raw()))
        .param("score", e.score() == null ? null : BigDecimal.valueOf(e.score()))
        .param("feedback", e.feedbackJson())
        .param("mis", e.misconception())
        .update();
    return id;
  }

  void setGraded(UUID answerId, double score, String confidence, UUID evaluationId) {
    jdbc.sql(
            "UPDATE quiz_answer SET status = 'GRADED', score = :s, confidence = :c, final_evaluation_id = :e, updated_at = now() WHERE id = :id")
        .param("s", BigDecimal.valueOf(score))
        .param("c", confidence)
        .param("e", evaluationId)
        .param("id", answerId)
        .update();
  }

  void setPending(UUID answerId) {
    jdbc.sql(
            "UPDATE quiz_answer SET status = 'PENDING', updated_at = now() WHERE id = :id AND status <> 'GRADED'")
        .param("id", answerId)
        .update();
  }

  void setDispute(UUID answerId, boolean disputed, @Nullable String reason) {
    jdbc.sql(
            "UPDATE quiz_answer SET disputed = :d, dispute_reason = :r, disputed_at = CASE WHEN :d THEN now() ELSE NULL END, updated_at = now() WHERE id = :id")
        .param("d", disputed)
        .param("r", disputed ? reason : null)
        .param("id", answerId)
        .update();
  }

  void submitted(
      UUID attemptId, String status, int correct, int total, @Nullable BigDecimal score) {
    jdbc.sql(
            """
            UPDATE quiz_attempt SET status = :st, objective_correct = :c, objective_total = :t, score = :s,
                   submitted_at = coalesce(submitted_at, now()), graded_at = CASE WHEN :st = 'GRADED' THEN now() ELSE graded_at END
            WHERE id = :a
            """)
        .param("st", status)
        .param("c", correct)
        .param("t", total)
        .param("s", score)
        .param("a", attemptId)
        .update();
  }

  void setGradingJob(UUID attemptId, UUID jobId) {
    jdbc.sql("UPDATE quiz_attempt SET grading_job_id = :j WHERE id = :a")
        .param("j", jobId)
        .param("a", attemptId)
        .update();
  }

  Optional<EvaluationRow> evaluation(UUID evaluationId) {
    return jdbc.sql(
            """
            SELECT id, answer_id, grader_type, model, is_second_opinion, outcome, criteria::text AS criteria, raw_score,
                   discrete_score, feedback::text AS feedback, misconception, created_at
            FROM answer_evaluation WHERE id = :e
            """)
        .param("e", evaluationId)
        .query(AttemptRepository::evaluation)
        .optional();
  }

  /** The latest evaluation of an answer (for a pending answer whose last try failed). */
  Optional<EvaluationRow> latestEvaluation(UUID answerId) {
    return jdbc.sql(
            """
            SELECT id, answer_id, grader_type, model, is_second_opinion, outcome, criteria::text AS criteria, raw_score,
                   discrete_score, feedback::text AS feedback, misconception, created_at
            FROM answer_evaluation WHERE answer_id = :a ORDER BY created_at DESC LIMIT 1
            """)
        .param("a", answerId)
        .query(AttemptRepository::evaluation)
        .optional();
  }

  record HistoryRow(
      UUID id,
      UUID quizId,
      @Nullable String topicTitle,
      @Nullable Instant submittedAt,
      @Nullable BigDecimal score,
      int correct,
      int total,
      int aiEvaluated,
      int pending) {}

  List<HistoryRow> history(
      UUID projectId, UUID userId, @Nullable UUID topicId, int page, int size) {
    return jdbc.sql(
            """
            SELECT a.id, a.quiz_id, t.title, a.submitted_at, a.score, coalesce(a.objective_correct, 0) AS c,
                   coalesce(a.objective_total, 0) AS t,
                   (SELECT count(*) FROM quiz_answer x JOIN answer_evaluation e ON e.id = x.final_evaluation_id
                     WHERE x.attempt_id = a.id AND e.grader_type = 'LLM') AS ai,
                   (SELECT count(*) FROM quiz_answer x WHERE x.attempt_id = a.id AND x.status = 'PENDING') AS pending
            FROM quiz_attempt a JOIN quiz q ON q.id = a.quiz_id LEFT JOIN topic t ON t.id = q.topic_id
            WHERE q.project_id = :p AND a.user_id = :u AND a.status <> 'IN_PROGRESS' AND (CAST(:t AS uuid) IS NULL OR q.topic_id = :t)
            ORDER BY a.submitted_at DESC, a.id LIMIT :size OFFSET :off
            """)
        .param("p", projectId)
        .param("u", userId)
        .param("t", topicId)
        .param("size", size)
        .param("off", page * size)
        .query((rs, n) ->
            new HistoryRow(
                rs.getObject("id", UUID.class),
                rs.getObject("quiz_id", UUID.class),
                rs.getString("title"),
                instant(rs.getTimestamp("submitted_at")),
                rs.getBigDecimal("score"),
                rs.getInt("c"),
                rs.getInt("t"),
                rs.getInt("ai"),
                rs.getInt("pending")))
        .list();
  }

  long historyCount(UUID projectId, UUID userId, @Nullable UUID topicId) {
    return jdbc.sql(
            """
            SELECT count(*) FROM quiz_attempt a JOIN quiz q ON q.id = a.quiz_id
            WHERE q.project_id = :p AND a.user_id = :u AND a.status <> 'IN_PROGRESS' AND (CAST(:t AS uuid) IS NULL OR q.topic_id = :t)
            """)
        .param("p", projectId)
        .param("u", userId)
        .param("t", topicId)
        .query(Long.class)
        .single();
  }

  private static AttemptRow attempt(ResultSet rs, int n) throws SQLException {
    return new AttemptRow(
        rs.getObject("id", UUID.class),
        rs.getObject("quiz_id", UUID.class),
        rs.getObject("user_id", UUID.class),
        rs.getString("status"),
        (Integer) intOrNull(rs, "objective_correct"),
        (Integer) intOrNull(rs, "objective_total"),
        rs.getBigDecimal("score"),
        rs.getTimestamp("started_at").toInstant(),
        instant(rs.getTimestamp("submitted_at")),
        instant(rs.getTimestamp("graded_at")),
        rs.getObject("grading_job_id", UUID.class));
  }

  private static EvaluationRow evaluation(ResultSet rs, int n) throws SQLException {
    return new EvaluationRow(
        rs.getObject("id", UUID.class),
        rs.getObject("answer_id", UUID.class),
        rs.getString("grader_type"),
        rs.getString("model"),
        rs.getBoolean("is_second_opinion"),
        rs.getString("outcome"),
        rs.getString("criteria"),
        rs.getBigDecimal("raw_score"),
        rs.getBigDecimal("discrete_score"),
        rs.getString("feedback"),
        rs.getString("misconception"),
        rs.getTimestamp("created_at").toInstant());
  }

  private static @Nullable Integer intOrNull(ResultSet rs, String column) throws SQLException {
    int v = rs.getInt(column);
    return rs.wasNull() ? null : v;
  }

  private static @Nullable Instant instant(@Nullable Timestamp t) {
    return t == null ? null : t.toInstant();
  }
}
