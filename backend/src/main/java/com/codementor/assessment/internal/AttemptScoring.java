package com.codementor.assessment.internal;

import com.codementor.assessment.internal.AttemptRepository.AnswerRow;
import com.codementor.assessment.internal.AttemptRepository.AttemptRow;
import com.codementor.assessment.internal.QuizRepository.QuestionRow;
import com.codementor.assessment.internal.QuizRepository.QuizRow;
import com.codementor.learning.Topics;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** Attempt totals and topic completion (shared by submission and the grading job). */
@Component
class AttemptScoring {

  private final AttemptRepository attempts;
  private final QuizRepository quizzes;
  private final Topics topics;

  AttemptScoring(AttemptRepository attempts, QuizRepository quizzes, Topics topics) {
    this.attempts = attempts;
    this.quizzes = quizzes;
    this.topics = topics;
  }

  /**
   * Recomputes the attempt's objective count, score and status from its answers; completes the
   * topic when the quiz is passed (FR-058). {@code status} is the state when answers are pending.
   */
  void finish(UUID attemptId, String statusWhilePending) {
    AttemptRow a = attempts.attempt(attemptId).orElseThrow();
    Map<UUID, QuestionRow> questions = new LinkedHashMap<>();
    for (QuestionRow q : quizzes.questions(a.quizId())) questions.put(q.id(), q);
    int correct = 0;
    int total = 0;
    List<Double> scores = new ArrayList<>();
    boolean pending = false;
    for (AnswerRow r : attempts.answers(attemptId)) {
      QuestionRow q = questions.get(r.questionId());
      if (!QuizService.answerFormat(q).equals("TEXT")) {
        total++;
        if (r.score() != null && r.score().doubleValue() == 1) correct++;
      }
      if (r.status().equals("GRADED")) scores.add(r.score().doubleValue());
      else {
        scores.add(null);
        pending = true;
      }
    }
    BigDecimal score = GradingRules.attemptScore(scores);
    attempts.submitted(attemptId, pending ? statusWhilePending : "GRADED", correct, total, score);
    QuizRow quiz = quizzes.quiz(a.quizId()).orElseThrow();
    if (!pending && GradingRules.passes(score) && quiz.topicId() != null) {
      topics.advance(quiz.topicId(), a.userId(), "COMPLETED");
    }
  }
}
