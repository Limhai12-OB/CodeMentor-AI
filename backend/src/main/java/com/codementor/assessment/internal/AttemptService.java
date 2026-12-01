package com.codementor.assessment.internal;

import com.codementor.assessment.internal.AttemptRepository.AnswerRow;
import com.codementor.assessment.internal.AttemptRepository.AttemptRow;
import com.codementor.assessment.internal.AttemptRepository.EvaluationRow;
import com.codementor.assessment.internal.AttemptRepository.NewEvaluation;
import com.codementor.assessment.internal.GradingRules.AnswerInput;
import com.codementor.assessment.internal.QuizRepository.QuestionRow;
import com.codementor.assessment.internal.QuizRepository.QuizRow;
import com.codementor.assessment.internal.QuizRepository.RefRow;
import com.codementor.jobs.JobRef;
import com.codementor.jobs.JobType;
import com.codementor.jobs.JobView;
import com.codementor.jobs.Jobs;
import com.codementor.learning.Topics;
import com.codementor.shared.ApiException;
import com.codementor.shared.ErrorCode;
import com.codementor.shared.LearningActivity;
import com.codementor.shared.LocalUser;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Attempts (API_CONTRACTS.md §8; FR-095–FR-098, FR-100, FR-102): answers are revealed only after
 * submission; objective answers are graded here, deterministically; free text goes to the
 * GRADE_ATTEMPT job and is PENDING until graded.
 */
@Service
class AttemptService {

  @io.swagger.v3.oas.annotations.media.Schema(name = "AttemptAnswerState")
  record AnswerState(UUID questionId, boolean answered, boolean hintUsed) {}

  @io.swagger.v3.oas.annotations.media.Schema(name = "AttemptView")
  record AttemptView(
      UUID id,
      UUID quizId,
      String status,
      Instant startedAt,
      @Nullable Instant submittedAt,
      List<AnswerState> answers) {}

  @io.swagger.v3.oas.annotations.media.Schema(name = "ExpectedAnswer")
  record Expected(
      @Nullable Integer correctIndex,
      @Nullable Boolean correctBoolean,
      @Nullable List<String> accepted,
      @Nullable String modelAnswer) {}

  @io.swagger.v3.oas.annotations.media.Schema(name = "CriterionResult")
  record CriterionView(String id, String criterion, String judgement, String reason) {}

  @io.swagger.v3.oas.annotations.media.Schema(name = "AnswerFeedback")
  record FeedbackView(String didWell, String improve, String keyIdea) {}

  @io.swagger.v3.oas.annotations.media.Schema(name = "AnswerEvidence")
  record EvidenceView(String marker, UUID fileId, String path, int startLine, int endLine) {}

  @io.swagger.v3.oas.annotations.media.Schema(name = "AnswerResult")
  record AnswerResult(
      UUID questionId,
      String status,
      @Nullable BigDecimal score,
      @Nullable Boolean correct,
      @Nullable String confidence,
      @Nullable String grader,
      @Nullable AnswerInput yourAnswer,
      boolean hintUsed,
      Expected expected,
      @Nullable List<CriterionView> criteria,
      @Nullable FeedbackView feedback,
      @Nullable String misconception,
      String explanation,
      List<EvidenceView> evidence,
      boolean disputed,
      @Nullable String disputeReason,
      @Nullable String pendingReason) {}

  @io.swagger.v3.oas.annotations.media.Schema(name = "ObjectiveScore")
  record Objective(int correct, int total) {}

  @io.swagger.v3.oas.annotations.media.Schema(name = "AttemptResult")
  record AttemptResult(
      UUID id,
      UUID quizId,
      String status,
      Instant startedAt,
      @Nullable Instant submittedAt,
      List<AnswerState> answers,
      @Nullable BigDecimal score,
      Objective objective,
      int aiEvaluated,
      List<AnswerResult> results,
      @Nullable JobView gradingJob,
      boolean topicCompleted) {}

  record Started(AttemptView attempt, boolean created) {}

  private final ApplicationEventPublisher events;
  private final AttemptRepository attempts;
  private final QuizRepository quizzes;
  private final QuizService quizService;
  private final Topics topics;
  private final Jobs jobs;
  private final JsonMapper json;
  private final TransactionTemplate tx;
  private final AttemptScoring scoring;

  AttemptService(
      AttemptRepository attempts,
      QuizRepository quizzes,
      QuizService quizService,
      Topics topics,
      Jobs jobs,
      JsonMapper json,
      TransactionTemplate tx,
      AttemptScoring scoring,
      ApplicationEventPublisher events) {
    this.events = events;
    this.attempts = attempts;
    this.quizzes = quizzes;
    this.quizService = quizService;
    this.topics = topics;
    this.jobs = jobs;
    this.json = json;
    this.tx = tx;
    this.scoring = scoring;
  }

  // ------------------------------------------------------------------------ start / resume

  Started start(UUID quizId) {
    QuizRow quiz = quizService.quiz(quizId);
    if (!quiz.status().equals("READY")) {
      throw new ApiException(
          ErrorCode.QUIZ_NOT_READY, "This quiz isn't ready.", "Wait for generation to finish.");
    }
    var existing = attempts.inProgress(quizId, LocalUser.ID);
    if (existing.isPresent()) return new Started(view(existing.get()), false);
    List<UUID> questionIds = quizzes.questions(quizId).stream().map(QuestionRow::id).toList();
    var created = attempts.create(quizId, LocalUser.ID, questionIds);
    // Another request created it first: resume that one.
    AttemptRow row =
        created
            .flatMap(attempts::attempt)
            .orElseGet(() -> attempts.inProgress(quizId, LocalUser.ID).orElseThrow());
    return new Started(view(row), created.isPresent());
  }

  AttemptView view(AttemptRow a) {
    List<AnswerState> states = new ArrayList<>();
    for (AnswerRow r : attempts.answers(a.id()))
      states.add(new AnswerState(r.questionId(), r.answerJson() != null, r.hintUsed()));
    return new AttemptView(a.id(), a.quizId(), a.status(), a.startedAt(), a.submittedAt(), states);
  }

  List<AttemptView> quizAttempts(UUID quizId) {
    quizService.quiz(quizId);
    return attempts.quizAttempts(quizId, LocalUser.ID).stream().map(this::view).toList();
  }

  // ------------------------------------------------------------------------ answers & hints

  void answer(UUID attemptId, UUID questionId, AnswerInput input) {
    AttemptRow a = attempt(attemptId);
    requireInProgress(a);
    QuestionRow q = question(a.quizId(), questionId);
    String format = QuizService.answerFormat(q);
    if (!GradingRules.matchesFormat(format, input)) {
      throw new ApiException(
          ErrorCode.VALIDATION_FAILED,
          "This question expects a " + format.toLowerCase(java.util.Locale.ROOT) + " answer.",
          switch (format) {
            case "CHOICE" -> "Send selectedIndex (0–3).";
            case "BOOLEAN" -> "Send booleanAnswer.";
            default -> "Send text (at most 2 000 characters).";
          });
    }
    attempts.saveAnswer(attemptId, questionId, json.writeValueAsString(input));
  }

  String hint(UUID attemptId, UUID questionId) {
    AttemptRow a = attempt(attemptId);
    QuestionRow q = question(a.quizId(), questionId);
    if (q.hint() == null) {
      throw new ApiException(ErrorCode.HINT_NOT_AVAILABLE, "This question has no hint.");
    }
    // Hint use is recorded only while answering; it never changes the grade (FR-102).
    if (a.status().equals("IN_PROGRESS") && attempts.markHintUsed(attemptId, questionId) > 0)
      publish(LearningActivity.Type.HINT_USED, a, "QUESTION", questionId, Map.of());
    return q.hint();
  }

  // ------------------------------------------------------------------------------ submit

  record FinalAnswer(UUID questionId, AnswerInput answer) {}

  /** Grades objective answers now; returns whether a grading job was started for free text. */
  AttemptResult submit(UUID attemptId, @Nullable List<FinalAnswer> finalAnswers) {
    AttemptRow a = attempt(attemptId);
    requireInProgress(a);
    if (finalAnswers != null)
      for (FinalAnswer f : finalAnswers) answer(attemptId, f.questionId(), f.answer());
    boolean needsAi =
        Boolean.TRUE.equals(
            tx.execute(status -> {
              AttemptRow locked = attempts.lock(attemptId).orElseThrow();
              requireInProgress(locked);
              return gradeDeterministic(locked);
            }));
    if (needsAi) startGrading(attemptId);
    return result(attemptId);
  }

  /**
   * Deterministic part of grading (inside the submit transaction): objective keys, short-answer
   * positive match and free-text pre-checks. Remaining free text becomes PENDING.
   */
  private boolean gradeDeterministic(AttemptRow a) {
    Map<UUID, QuestionRow> questions = new LinkedHashMap<>();
    for (QuestionRow q : quizzes.questions(a.quizId())) questions.put(q.id(), q);
    boolean pending = false;
    for (AnswerRow r : attempts.answers(a.id())) {
      QuestionRow q = questions.get(r.questionId());
      AnswerInput input =
          r.answerJson() == null ? null : json.readValue(r.answerJson(), AnswerInput.class);
      JsonNode expected = json.readTree(q.expectedAnswerJson());
      if (QuizService.answerFormat(q).equals("TEXT")) {
        String text = input == null ? null : input.text();
        String skip = GradingRules.precheck(text, q.prompt(), q.type());
        if (skip != null) {
          deterministic(r, 0, Map.of("reason", skip));
          continue;
        }
        if (q.type().equals("SHORT_ANSWER")
            && GradingRules.shortAnswerMatches(text, strings(expected.get("accepted")))) {
          deterministic(r, 1, Map.of("reason", "ACCEPTED_MATCH"));
          continue;
        }
        attempts.setPending(r.id());
        pending = true;
      } else {
        Integer key = expected.has("correctIndex") ? expected.get("correctIndex").asInt() : null;
        Boolean bool = expected.has("boolean") ? expected.get("boolean").asBoolean() : null;
        deterministic(r, GradingRules.objective(input, key, bool), null);
      }
    }
    finish(a.id(), pending ? "GRADING" : "GRADED");
    return pending;
  }

  private void deterministic(AnswerRow r, double score, @Nullable Map<String, Object> detail) {
    UUID e =
        attempts.addEvaluation(
            r.id(),
            new NewEvaluation(
                "DETERMINISTIC",
                null,
                null,
                null,
                false,
                "OK",
                null,
                null,
                score,
                detail == null ? null : json.writeValueAsString(detail),
                null));
    attempts.setGraded(r.id(), score, "HIGH", e);
  }

  void finish(UUID attemptId, String statusWhilePending) {
    scoring.finish(attemptId, statusWhilePending);
  }

  void startGrading(UUID attemptId) {
    JobRef job =
        jobs.submit(
            JobType.GRADE_ATTEMPT,
            quizzes.quiz(attempt(attemptId).quizId()).orElseThrow().projectId(),
            Map.of("attemptId", attemptId.toString(), "scope", "PENDING"));
    attempts.setGradingJob(attemptId, job.id());
  }

  /** POST /evaluate: grades PENDING answers again, or re-evaluates all free text (adds rows). */
  JobRef evaluate(UUID attemptId, String scope) {
    AttemptRow a = attempt(attemptId);
    if (a.submittedAt() == null) {
      throw new ApiException(ErrorCode.ATTEMPT_NOT_SUBMITTED, "Submit the attempt first.");
    }
    if (!scope.equals("PENDING") && !scope.equals("ALL_FREE_TEXT")) {
      throw new ApiException(
          ErrorCode.VALIDATION_FAILED,
          "Unknown scope " + scope + ".",
          "Use PENDING or ALL_FREE_TEXT.");
    }
    if (a.gradingJobId() != null) {
      var running = jobs.find(a.gradingJobId()).filter(j -> !j.status().isTerminal());
      if (running.isPresent()) {
        throw new ApiException(
            ErrorCode.JOB_ALREADY_RUNNING,
            "This attempt is already being evaluated.",
            "Wait for it to finish.",
            Map.of("job", running.get()));
      }
    }
    UUID projectId = quizzes.quiz(a.quizId()).orElseThrow().projectId();
    JobRef job =
        jobs.submit(
            JobType.GRADE_ATTEMPT,
            projectId,
            Map.of("attemptId", attemptId.toString(), "scope", scope));
    attempts.setGradingJob(attemptId, job.id());
    return job;
  }

  // ------------------------------------------------------------------------------ disputes

  /** History (FR-111) for an action on this attempt's quiz. */
  private void publish(
      LearningActivity.Type type,
      AttemptRow a,
      String refType,
      UUID refId,
      Map<String, Object> payload) {
    QuizRepository.QuizRow quiz = quizzes.quiz(a.quizId()).orElseThrow();
    events.publishEvent(
        new LearningActivity(
            type, quiz.projectId(), a.userId(), quiz.topicId(), refType, refId, payload));
  }

  AnswerResult dispute(UUID attemptId, UUID questionId, boolean disputed, @Nullable String reason) {
    AttemptRow a = attempt(attemptId);
    if (a.submittedAt() == null) {
      throw new ApiException(
          ErrorCode.ATTEMPT_NOT_SUBMITTED, "Grades can be disputed after submission.");
    }
    if (reason != null && reason.length() > 500) {
      throw new ApiException(
          ErrorCode.VALIDATION_FAILED, "The reason is too long.", "Use at most 500 characters.");
    }
    AnswerRow r = answerRow(a, questionId);
    attempts.setDispute(
        r.id(), disputed, reason == null || reason.isBlank() ? null : reason.strip());
    // Mastery is recomputed without disputed answers (ASSESSMENT_ENGINE §6); the reason isn't
    // copied.
    publish(
        LearningActivity.Type.ANSWER_DISPUTED,
        a,
        "QUESTION",
        questionId,
        Map.of("disputed", disputed, "attemptId", attemptId.toString()));
    return result(attemptId).results().stream()
        .filter(x -> x.questionId().equals(questionId))
        .findFirst()
        .orElseThrow();
  }

  // ------------------------------------------------------------------------------ results

  AttemptResult result(UUID attemptId) {
    AttemptRow a = attempt(attemptId);
    QuizRow quiz = quizzes.quiz(a.quizId()).orElseThrow();
    AttemptView v = view(a);
    boolean revealed = a.submittedAt() != null;
    List<AnswerResult> results = new ArrayList<>();
    int ai = 0;
    if (revealed) {
      Map<UUID, QuestionRow> questions = new LinkedHashMap<>();
      for (QuestionRow q : quizzes.questions(a.quizId())) questions.put(q.id(), q);
      Map<UUID, List<RefRow>> refs = new LinkedHashMap<>();
      for (RefRow r : quizzes.references(a.quizId()))
        refs.computeIfAbsent(r.questionId(), k -> new ArrayList<>()).add(r);
      for (AnswerRow r : attempts.answers(attemptId)) {
        AnswerResult res =
            answerResult(
                questions.get(r.questionId()), r, refs.getOrDefault(r.questionId(), List.of()));
        if (res.grader() != null && !res.grader().equals("DETERMINISTIC")) ai++;
        results.add(res);
      }
    }
    int correct = a.objectiveCorrect() == null ? 0 : a.objectiveCorrect();
    int total = a.objectiveTotal() == null ? 0 : a.objectiveTotal();
    JobView job = a.gradingJobId() == null ? null : jobs.find(a.gradingJobId()).orElse(null);
    boolean completed =
        a.status().equals("GRADED")
            && GradingRules.passes(a.score())
            && quiz.topicId() != null
            && topics
                .context(quiz.topicId(), a.userId())
                .map(t -> t.status().equals("COMPLETED"))
                .orElse(false);
    return new AttemptResult(
        a.id(),
        a.quizId(),
        a.status(),
        a.startedAt(),
        a.submittedAt(),
        v.answers(),
        a.score(),
        new Objective(correct, total),
        ai,
        results,
        job,
        completed);
  }

  AnswerResult answerResult(QuestionRow q, AnswerRow r, List<RefRow> refs) {
    JsonNode exp = json.readTree(q.expectedAnswerJson());
    Expected expected =
        new Expected(
            exp.has("correctIndex") ? exp.get("correctIndex").asInt() : null,
            exp.has("boolean") ? exp.get("boolean").asBoolean() : null,
            exp.has("accepted") ? strings(exp.get("accepted")) : null,
            exp.has("modelAnswer") ? exp.get("modelAnswer").asString() : null);
    AnswerInput yours =
        r.answerJson() == null ? null : json.readValue(r.answerJson(), AnswerInput.class);
    EvaluationRow e =
        r.finalEvaluationId() == null
            ? null
            : attempts.evaluation(r.finalEvaluationId()).orElse(null);
    List<CriterionView> criteria = null;
    FeedbackView feedback = null;
    String misconception = null;
    String grader = null;
    if (e != null) {
      grader = e.graderType().equals("LLM") ? e.model() : "DETERMINISTIC";
      if (e.criteriaJson() != null) {
        Map<String, String> names = new LinkedHashMap<>();
        if (q.rubricJson() != null)
          for (JsonNode c : json.readTree(q.rubricJson()))
            names.put(c.get("id").asString(), c.get("criterion").asString());
        criteria = new ArrayList<>();
        for (JsonNode c : json.readTree(e.criteriaJson())) {
          String id = c.get("id").asString();
          criteria.add(
              new CriterionView(
                  id,
                  names.getOrDefault(id, id),
                  c.get("judgement").asString(),
                  c.get("reason").asString()));
        }
      }
      if (e.graderType().equals("LLM") && e.feedbackJson() != null) {
        JsonNode f = json.readTree(e.feedbackJson());
        feedback =
            new FeedbackView(
                f.get("didWell").asString(),
                f.get("improve").asString(),
                f.get("keyIdea").asString());
      }
      misconception = e.misconception();
    }
    String pendingReason = null;
    if (r.status().equals("PENDING")) {
      pendingReason =
          attempts
              .latestEvaluation(r.id())
              .filter(x -> !x.outcome().equals("OK"))
              .map(x -> x.outcome().equals("UNAVAILABLE") ? "AI_UNAVAILABLE" : "COULD_NOT_EVALUATE")
              .orElse(null);
    }
    List<EvidenceView> evidence = new ArrayList<>();
    for (RefRow ref : refs)
      evidence.add(
          new EvidenceView(
              "{{cite:" + ref.fileId() + ":" + ref.startLine() + "-" + ref.endLine() + "}}",
              ref.fileId(),
              ref.path(),
              ref.startLine(),
              ref.endLine()));
    Boolean correct = r.score() == null ? null : r.score().doubleValue() == 1;
    return new AnswerResult(
        q.id(),
        r.status(),
        r.score(),
        correct,
        r.confidence(),
        grader,
        yours,
        r.hintUsed(),
        expected,
        criteria,
        feedback,
        misconception,
        q.explanation(),
        evidence,
        r.disputed(),
        r.disputeReason(),
        pendingReason);
  }

  // ------------------------------------------------------------------------------ helpers

  AttemptRow attempt(UUID attemptId) {
    AttemptRow a =
        attempts
            .attempt(attemptId)
            .orElseThrow(() -> new ApiException(ErrorCode.ATTEMPT_NOT_FOUND, "Attempt not found."));
    if (!a.userId().equals(LocalUser.ID))
      throw new ApiException(ErrorCode.ATTEMPT_NOT_FOUND, "Attempt not found.");
    return a;
  }

  private static void requireInProgress(AttemptRow a) {
    if (!a.status().equals("IN_PROGRESS")) {
      throw new ApiException(
          ErrorCode.ATTEMPT_ALREADY_SUBMITTED,
          "This attempt was already submitted.",
          "Start a new attempt to retake the quiz.");
    }
  }

  private QuestionRow question(UUID quizId, UUID questionId) {
    return quizzes.questions(quizId).stream()
        .filter(q -> q.id().equals(questionId))
        .findFirst()
        .orElseThrow(() ->
            new ApiException(ErrorCode.QUESTION_NOT_FOUND, "Question not found in this quiz."));
  }

  private AnswerRow answerRow(AttemptRow a, UUID questionId) {
    return attempts.answers(a.id()).stream()
        .filter(r -> r.questionId().equals(questionId))
        .findFirst()
        .orElseThrow(() ->
            new ApiException(ErrorCode.QUESTION_NOT_FOUND, "Question not found in this attempt."));
  }

  static List<String> strings(@Nullable JsonNode n) {
    List<String> out = new ArrayList<>();
    if (n != null && n.isArray()) for (JsonNode x : n) out.add(x.asString());
    return out;
  }
}
