package com.codementor.assessment.internal;

import com.codementor.assessment.internal.AttemptRepository.AnswerRow;
import com.codementor.assessment.internal.AttemptRepository.AttemptRow;
import com.codementor.assessment.internal.AttemptRepository.NewEvaluation;
import com.codementor.assessment.internal.GradingRules.AnswerInput;
import com.codementor.assessment.internal.QuizRepository.QuestionRow;
import com.codementor.assessment.internal.QuizRepository.RefRow;
import com.codementor.jobs.JobContext;
import com.codementor.jobs.JobHandler;
import com.codementor.jobs.JobType;
import com.codementor.shared.ApiException;
import com.codementor.shared.ErrorCode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * Rubric grading of an attempt's free-text answers (ASSESSMENT_ENGINE.md §5; FR-096, FR-100). Every
 * run adds {@code answer_evaluation} rows. When the AI is unavailable or the output can't be
 * validated, the answer stays PENDING (never a silent default score) and the attempt is
 * PARTIALLY_PENDING until the learner asks for evaluation again.
 */
@Component
class GradingJob implements JobHandler {

  private static final Logger log = LoggerFactory.getLogger(GradingJob.class);

  private final AttemptRepository attempts;
  private final QuizRepository quizzes;
  private final AttemptScoring service;
  private final RubricGrader grader;
  private final JsonMapper json;

  GradingJob(
      AttemptRepository attempts,
      QuizRepository quizzes,
      AttemptScoring service,
      RubricGrader grader,
      JsonMapper json) {
    this.attempts = attempts;
    this.quizzes = quizzes;
    this.service = service;
    this.grader = grader;
    this.json = json;
  }

  @Override
  public JobType type() {
    return JobType.GRADE_ATTEMPT;
  }

  @Override
  public void run(JobContext ctx) {
    UUID attemptId = UUID.fromString(String.valueOf(ctx.params().get("attemptId")));
    boolean all = "ALL_FREE_TEXT".equals(String.valueOf(ctx.params().get("scope")));
    AttemptRow a = attempts.attempt(attemptId).orElseThrow();
    UUID projectId = quizzes.quiz(a.quizId()).orElseThrow().projectId();
    Map<UUID, QuestionRow> questions = new LinkedHashMap<>();
    for (QuestionRow q : quizzes.questions(a.quizId())) questions.put(q.id(), q);
    Map<UUID, List<RefRow>> refs = new LinkedHashMap<>();
    for (RefRow r : quizzes.references(a.quizId()))
      refs.computeIfAbsent(r.questionId(), k -> new ArrayList<>()).add(r);

    List<AnswerRow> todo = new ArrayList<>();
    for (AnswerRow r : attempts.answers(attemptId)) {
      QuestionRow q = questions.get(r.questionId());
      if (!QuizService.answerFormat(q).equals("TEXT")) continue;
      if (r.status().equals("PENDING")) todo.add(r);
      else if (all && r.status().equals("GRADED") && gradedByModel(r)) todo.add(r);
    }
    ctx.stage("GRADING");
    ctx.counter("answersTotal", todo.size());
    int done = 0;
    int pending = 0;
    boolean offline = false;
    for (AnswerRow r : todo) {
      ctx.throwIfCancelled();
      QuestionRow q = questions.get(r.questionId());
      if (offline) {
        if (r.status().equals("PENDING")) pending++;
        continue;
      }
      ctx.message("Evaluating answer " + (done + 1) + " of " + todo.size() + "…");
      AnswerInput input = json.readValue(r.answerJson(), AnswerInput.class);
      try {
        RubricGrader.Grade g =
            grader.grade(projectId, q, refs.getOrDefault(q.id(), List.of()), input.text());
        UUID finalId = null;
        for (RubricGrader.Run run : g.runs()) {
          UUID id =
              attempts.addEvaluation(
                  r.id(),
                  new NewEvaluation(
                      "LLM",
                      run.model(),
                      null,
                      run.seed(),
                      run.seed() != null,
                      "OK",
                      json.writeValueAsString(run.judgements()),
                      run.aggregate().raw(),
                      run.aggregate().score(),
                      json.writeValueAsString(run.feedback()),
                      run.misconception()));
          // The shown evaluation is the run whose score is final (the lower one on disagreement).
          if (finalId == null || run.aggregate().score() == g.score()) finalId = id;
        }
        attempts.setGraded(r.id(), g.score(), g.confidence(), finalId);
      } catch (ApiException e) {
        String outcome =
            switch (e.code()) {
              case AI_UNAVAILABLE, AI_BUSY, MODEL_NOT_INSTALLED, MODEL_LOAD_FAILED -> "UNAVAILABLE";
              case GENERATION_TIMEOUT -> "TIMEOUT";
              default -> "INVALID_OUTPUT";
            };
        log.info("Answer {} not evaluated: {} ({})", r.id(), e.code(), e.getMessage());
        attempts.addEvaluation(
            r.id(),
            new NewEvaluation(
                "LLM", null, null, null, false, outcome, null, null, null, null, null));
        attempts.setPending(r.id());
        if (r.status().equals("PENDING")) pending++;
        // Offline: the rest stays pending without more calls.
        if (outcome.equals("UNAVAILABLE")) offline = true;
      }
      done++;
      ctx.counter("answersDone", done);
      ctx.progress((double) done / Math.max(1, todo.size()));
    }
    service.finish(attemptId, "PARTIALLY_PENDING");
    ctx.result("ATTEMPT", attemptId);
    ctx.message(
        pending == 0
            ? "All answers evaluated"
            : pending + " answer(s) still pending" + (offline ? " (AI unavailable)" : ""));
    if (offline && pending == todo.size() && !todo.isEmpty()) {
      throw new ApiException(
          ErrorCode.AI_UNAVAILABLE,
          "The AI isn't available, so written answers are waiting for evaluation.",
          "Start Ollama, then choose “Evaluate pending answers”.");
    }
  }

  private boolean gradedByModel(AnswerRow r) {
    return r.finalEvaluationId() != null
        && attempts
            .evaluation(r.finalEvaluationId())
            .map(e -> e.graderType().equals("LLM"))
            .orElse(false);
  }
}
