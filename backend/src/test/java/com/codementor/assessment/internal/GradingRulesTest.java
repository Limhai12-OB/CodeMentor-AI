package com.codementor.assessment.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.codementor.assessment.internal.GradingRules.AnswerInput;
import com.codementor.assessment.internal.GradingRules.Judgement;
import com.codementor.assessment.internal.GradingRules.RubricCriterion;
import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

/** ASSESSMENT_ENGINE §5 deterministic grading (P8-06, P8-07, P8-08; FR-095, FR-096, FR-058). */
class GradingRulesTest {

  static final List<RubricCriterion> RUBRIC =
      List.of(
          new RubricCriterion("c1", "Says both saves roll back", 3, true),
          new RubricCriterion("c2", "Names @Transactional", 1, false),
          new RubricCriterion("c3", "Refers to the project code", 1, false));

  static List<Judgement> judged(String... j) {
    return Arrays.stream(new int[] {0, 1, 2})
        .mapToObj(i -> new Judgement("c" + (i + 1), j[i], "r", null))
        .toList();
  }

  @Test
  void objectiveAnswersAndFormats() {
    assertThat(GradingRules.objective(new AnswerInput(2, null, null), 2, null)).isEqualTo(1);
    assertThat(GradingRules.objective(new AnswerInput(1, null, null), 2, null)).isZero();
    assertThat(GradingRules.objective(new AnswerInput(null, false, null), null, false))
        .isEqualTo(1);
    assertThat(GradingRules.objective(null, 2, null)).isZero();
    assertThat(GradingRules.matchesFormat("CHOICE", new AnswerInput(3, null, null))).isTrue();
    assertThat(GradingRules.matchesFormat("CHOICE", new AnswerInput(4, null, null))).isFalse();
    assertThat(GradingRules.matchesFormat("CHOICE", new AnswerInput(1, true, null))).isFalse();
    assertThat(GradingRules.matchesFormat("BOOLEAN", new AnswerInput(null, null, "yes"))).isFalse();
    assertThat(GradingRules.matchesFormat("TEXT", new AnswerInput(null, null, "x".repeat(2001))))
        .isFalse();
  }

  @Test
  void shortAnswerPositiveMatchOnly() {
    List<String> accepted = List.of("@Transactional", "save()");
    assertThat(GradingRules.shortAnswerMatches("`@transactional`", accepted)).isTrue();
    assertThat(GradingRules.shortAnswerMatches("  @Transactional. ", accepted)).isTrue();
    assertThat(GradingRules.shortAnswerMatches("the save", accepted)).isTrue();
    assertThat(GradingRules.shortAnswerMatches("save", accepted)).isTrue();
    // No match is not a wrong answer: it goes to rubric grading.
    assertThat(GradingRules.shortAnswerMatches("the transactional annotation", accepted)).isFalse();
    assertThat(GradingRules.shortAnswerMatches("", accepted)).isFalse();
  }

  @Test
  void precheckSkipsTheModelForEmptyShortOrCopiedAnswers() {
    String prompt = "Explain why both saves in addPet roll back together.";
    assertThat(GradingRules.precheck("  ", prompt, "EXPLANATION")).isEqualTo("EMPTY");
    assertThat(GradingRules.precheck("rollback", prompt, "EXPLANATION")).isEqualTo("TOO_SHORT");
    assertThat(GradingRules.precheck("rollback", prompt, "SHORT_ANSWER")).isNull();
    assertThat(
            GradingRules.precheck(
                "Explain why both saves in addPet roll back together", prompt, "EXPLANATION"))
        .isEqualTo("COPIES_QUESTION");
    assertThat(
            GradingRules.precheck(
                "The method is transactional, so an exception undoes both.", prompt, "EXPLANATION"))
        .isNull();
  }

  @Test
  void aggregationFollowsTheFormula() {
    assertThat(GradingRules.aggregate(RUBRIC, judged("MET", "MET", "MET")))
        .isEqualTo(new GradingRules.Aggregate(1, 1));
    // raw = (3 + 0.5 + 0) / 5 = 0.7 → 0.5
    assertThat(GradingRules.aggregate(RUBRIC, judged("MET", "PARTIAL", "NOT_MET")))
        .isEqualTo(new GradingRules.Aggregate(0.7, 0.5));
    // raw = 0.4 with the critical criterion missed → 0.5 (≥ 0.40)
    assertThat(GradingRules.aggregate(RUBRIC, judged("NOT_MET", "MET", "MET")))
        .isEqualTo(new GradingRules.Aggregate(0.4, 0.5));
    // critical NOT_MET caps at 0.5 even when raw ≥ 0.8
    var heavy =
        List.of(
            new RubricCriterion("c1", "x", 1, true),
            new RubricCriterion("c2", "y", 3, false),
            new RubricCriterion("c3", "z", 3, false));
    assertThat(GradingRules.aggregate(heavy, judged("NOT_MET", "MET", "MET")).score())
        .isEqualTo(0.5);
    assertThat(GradingRules.aggregate(RUBRIC, judged("PARTIAL", "NOT_MET", "NOT_MET")))
        .isEqualTo(new GradingRules.Aggregate(0.3, 0));
    assertThat(GradingRules.complete(RUBRIC, judged("MET", "MET", "MET"))).isTrue();
    assertThat(GradingRules.complete(RUBRIC, List.of(new Judgement("c1", "MET", "r", null))))
        .isFalse();
  }

  @Test
  void confidenceAndBorderline() {
    assertThat(GradingRules.borderline(RUBRIC, judged("MET", "MET", "MET"), 1)).isFalse();
    assertThat(GradingRules.borderline(RUBRIC, judged("MET", "PARTIAL", "NOT_MET"), 0.7)).isTrue();
    assertThat(GradingRules.borderline(RUBRIC, judged("PARTIAL", "MET", "MET"), 0.7)).isTrue();
    assertThat(GradingRules.confidence(false, 1.0, null, false)).isEqualTo("HIGH");
    assertThat(GradingRules.confidence(true, 0.5, 0.5, false)).isEqualTo("MEDIUM");
    assertThat(GradingRules.confidence(true, 0.5, 1.0, false)).isEqualTo("LOW");
    assertThat(GradingRules.confidence(false, 1.0, null, true)).isEqualTo("LOW");
    assertThat(GradingRules.unusualLength("ok", "A much longer model answer here")).isTrue();
  }

  @Test
  void attemptScoreAndTopicCompletion() {
    assertThat(GradingRules.attemptScore(Arrays.asList(1.0, 0.5, 1.0, 0.0)))
        .isEqualByComparingTo("0.625");
    assertThat(GradingRules.attemptScore(Arrays.asList(1.0, null))).isNull();
    assertThat(GradingRules.passes(new BigDecimal("0.7"))).isTrue();
    assertThat(GradingRules.passes(new BigDecimal("0.699"))).isFalse();
    assertThat(GradingRules.passes(null)).isFalse();
  }
}
