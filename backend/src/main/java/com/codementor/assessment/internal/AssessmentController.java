package com.codementor.assessment.internal;

import com.codementor.assessment.internal.AttemptRepository.HistoryRow;
import com.codementor.assessment.internal.AttemptService.AnswerResult;
import com.codementor.assessment.internal.AttemptService.AttemptResult;
import com.codementor.assessment.internal.AttemptService.AttemptView;
import com.codementor.assessment.internal.AttemptService.FinalAnswer;
import com.codementor.assessment.internal.GradingRules.AnswerInput;
import com.codementor.assessment.internal.QuizService.QuizStarted;
import com.codementor.assessment.internal.QuizService.QuizSummary;
import com.codementor.assessment.internal.QuizService.QuizView;
import com.codementor.jobs.JobRef;
import com.codementor.project.Projects;
import com.codementor.shared.ApiException;
import com.codementor.shared.ApiPaths;
import com.codementor.shared.ErrorCode;
import com.codementor.shared.LocalUser;
import com.codementor.shared.Page;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Practice API (API_CONTRACTS.md §8; FR-091–FR-102). */
@RestController
@Tag(name = "Practice")
@RequestMapping(ApiPaths.V1)
class AssessmentController {

  @Schema(name = "CreateQuizInput")
  record CreateQuizInput(@Nullable Integer questionCount, @Nullable List<String> types) {}

  @Schema(name = "SubmitAttemptInput")
  record SubmitInput(@Nullable List<SubmitAnswer> answers) {}

  @Schema(name = "SubmitAnswer")
  record SubmitAnswer(
      UUID questionId,
      @Nullable Integer selectedIndex,
      @Nullable Boolean booleanAnswer,
      @Nullable String text) {}

  @Schema(name = "EvaluateInput")
  record EvaluateInput(@Nullable String scope) {}

  @Schema(name = "EvaluateStarted")
  record EvaluateStarted(JobRef job) {}

  @Schema(name = "DisputeInput")
  record DisputeInput(@Nullable String reason) {}

  @Schema(name = "AnswerSaved")
  record AnswerSaved(UUID questionId, boolean answered) {}

  @Schema(name = "HintView")
  record HintView(String hint) {}

  @Schema(name = "AttemptObjective")
  record Objective(int correct, int total) {}

  @Schema(name = "AttemptSummary")
  record AttemptSummary(
      UUID id,
      UUID quizId,
      @Nullable String topicTitle,
      @Nullable Instant submittedAt,
      @Nullable BigDecimal score,
      Objective objective,
      int aiEvaluated,
      int pending) {}

  private final QuizService quizzes;
  private final AttemptService attempts;
  private final AttemptRepository attemptRepository;
  private final Projects projects;

  AssessmentController(
      QuizService quizzes,
      AttemptService attempts,
      AttemptRepository attemptRepository,
      Projects projects) {
    this.quizzes = quizzes;
    this.attempts = attempts;
    this.attemptRepository = attemptRepository;
    this.projects = projects;
  }

  // ---------------------------------------------------------------------------- quizzes

  @PostMapping("/topics/{topicId}/quizzes")
  @ResponseStatus(HttpStatus.ACCEPTED)
  @Operation(summary = "Generate a quiz for a topic (GENERATE_QUIZ job)")
  QuizStarted createQuiz(
      @PathVariable UUID topicId, @RequestBody(required = false) @Nullable CreateQuizInput input) {
    return quizzes.create(
        topicId,
        input == null ? null : input.questionCount(),
        input == null ? null : input.types());
  }

  @PostMapping("/projects/{projectId}/quizzes/weak-areas")
  @ResponseStatus(HttpStatus.ACCEPTED)
  @Operation(
      operationId = "createWeakAreasQuiz",
      summary = "Generate a quiz on your weak concepts across topics (409 NOT_ENOUGH_MASTERY_DATA)")
  QuizStarted createWeakAreasQuiz(
      @PathVariable UUID projectId,
      @RequestBody(required = false) @Nullable CreateQuizInput input) {
    return quizzes.createWeakAreas(projectId, input == null ? null : input.questionCount());
  }

  @GetMapping("/topics/{topicId}/quizzes")
  @Operation(summary = "Quizzes of a topic, newest first")
  List<QuizSummary> topicQuizzes(@PathVariable UUID topicId) {
    return quizzes.list(topicId);
  }

  @GetMapping("/quizzes/{quizId}")
  @Operation(summary = "A ready quiz; questions never include answers, rubric or explanation")
  QuizView quiz(@PathVariable UUID quizId) {
    return quizzes.view(quizId);
  }

  // ---------------------------------------------------------------------------- attempts

  @PostMapping("/quizzes/{quizId}/attempts")
  @Operation(summary = "Start an attempt (201), or resume the one in progress (200)")
  ResponseEntity<AttemptView> start(@PathVariable UUID quizId) {
    AttemptService.Started s = attempts.start(quizId);
    return ResponseEntity.status(s.created() ? HttpStatus.CREATED : HttpStatus.OK)
        .body(s.attempt());
  }

  @GetMapping("/quizzes/{quizId}/attempts")
  @Operation(summary = "Attempts of a quiz, newest first")
  List<AttemptView> quizAttempts(@PathVariable UUID quizId) {
    return attempts.quizAttempts(quizId);
  }

  @PutMapping("/attempts/{attemptId}/answers/{questionId}")
  @Operation(summary = "Save an answer (upsert)")
  AnswerSaved answer(
      @PathVariable UUID attemptId, @PathVariable UUID questionId, @RequestBody AnswerInput input) {
    attempts.answer(attemptId, questionId, input);
    return new AnswerSaved(questionId, true);
  }

  @PostMapping("/attempts/{attemptId}/questions/{questionId}/hint")
  @Operation(summary = "Reveal a question's hint (recorded; doesn't change grading)")
  HintView hint(@PathVariable UUID attemptId, @PathVariable UUID questionId) {
    return new HintView(attempts.hint(attemptId, questionId));
  }

  @PostMapping("/attempts/{attemptId}/submit")
  @Operation(
      summary =
          "Submit: 200 when everything was graded deterministically, 202 with gradingJob when written answers are being evaluated")
  ResponseEntity<AttemptResult> submit(
      @PathVariable UUID attemptId, @RequestBody(required = false) @Nullable SubmitInput input) {
    List<FinalAnswer> batch = null;
    if (input != null && input.answers() != null) {
      batch = new ArrayList<>();
      for (SubmitAnswer a : input.answers())
        batch.add(
            new FinalAnswer(
                a.questionId(), new AnswerInput(a.selectedIndex(), a.booleanAnswer(), a.text())));
    }
    AttemptResult r = attempts.submit(attemptId, batch);
    return ResponseEntity.status(r.status().equals("GRADED") ? HttpStatus.OK : HttpStatus.ACCEPTED)
        .body(r);
  }

  @GetMapping("/attempts/{attemptId}")
  @Operation(summary = "An attempt with results (answers revealed only after submission)")
  AttemptResult attempt(@PathVariable UUID attemptId) {
    return attempts.result(attemptId);
  }

  @PostMapping("/attempts/{attemptId}/evaluate")
  @ResponseStatus(HttpStatus.ACCEPTED)
  @Operation(summary = "Evaluate pending answers, or re-evaluate all written answers")
  EvaluateStarted evaluate(
      @PathVariable UUID attemptId, @RequestBody(required = false) @Nullable EvaluateInput input) {
    String scope = input == null || input.scope() == null ? "PENDING" : input.scope();
    return new EvaluateStarted(attempts.evaluate(attemptId, scope));
  }

  @PostMapping("/attempts/{attemptId}/answers/{questionId}/dispute")
  @Operation(summary = "Mark a grade as disputed (excluded from mastery)")
  AnswerResult dispute(
      @PathVariable UUID attemptId,
      @PathVariable UUID questionId,
      @RequestBody(required = false) @Nullable DisputeInput input) {
    return attempts.dispute(attemptId, questionId, true, input == null ? null : input.reason());
  }

  @DeleteMapping("/attempts/{attemptId}/answers/{questionId}/dispute")
  @Operation(summary = "Withdraw a dispute")
  AnswerResult undispute(@PathVariable UUID attemptId, @PathVariable UUID questionId) {
    return attempts.dispute(attemptId, questionId, false, null);
  }

  @GetMapping("/projects/{projectId}/attempts")
  @Operation(summary = "Submitted attempts of a project, newest first")
  Page<AttemptSummary> history(
      @PathVariable UUID projectId,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "20") int size,
      @RequestParam(required = false) @Nullable UUID topicId) {
    if (!projects.exists(projectId)) {
      throw new ApiException(ErrorCode.PROJECT_NOT_FOUND, "Project not found.");
    }
    if (page < 0 || size < 1 || size > 100) {
      throw new ApiException(
          ErrorCode.VALIDATION_FAILED, "Invalid page.", "Use page ≥ 0 and size 1–100.");
    }
    List<AttemptSummary> items = new ArrayList<>();
    for (HistoryRow h : attemptRepository.history(projectId, LocalUser.ID, topicId, page, size)) {
      items.add(
          new AttemptSummary(
              h.id(),
              h.quizId(),
              h.topicTitle(),
              h.submittedAt(),
              h.score(),
              new Objective(h.correct(), h.total()),
              h.aiEvaluated(),
              h.pending()));
    }
    return Page.of(
        items, page, size, attemptRepository.historyCount(projectId, LocalUser.ID, topicId));
  }
}
