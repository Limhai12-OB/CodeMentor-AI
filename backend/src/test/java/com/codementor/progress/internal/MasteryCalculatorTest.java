package com.codementor.progress.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.codementor.assessment.GradedAnswers.Evidence;
import com.codementor.progress.internal.MasteryCalculator.Mastery;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** P9-03: mastery estimate per concept (ASSESSMENT_ENGINE.md §6; FR-114/115, AC-PR-02). */
class MasteryCalculatorTest {

  static final Instant NOW = Instant.parse("2026-12-01T12:00:00Z");

  static Evidence answer(double score, String confidence, int daysAgo, String... concepts) {
    return new Evidence(
        UUID.randomUUID(),
        List.of(concepts),
        score,
        confidence,
        false,
        false,
        NOW.minus(Duration.ofDays(daysAgo)));
  }

  static Mastery only(List<Evidence> evidence) {
    List<Mastery> all = MasteryCalculator.compute(evidence, NOW);
    assertThat(all).hasSize(1);
    return all.getFirst();
  }

  @Test
  void weightHalvesEvery14DaysAndDependsOnConfidence() {
    assertThat(MasteryCalculator.weight(answer(1, "HIGH", 0, "c"), NOW)).isEqualTo(1.0);
    assertThat(MasteryCalculator.weight(answer(1, "HIGH", 14, "c"), NOW))
        .isCloseTo(0.5, within(1e-9));
    assertThat(MasteryCalculator.weight(answer(1, "HIGH", 28, "c"), NOW))
        .isCloseTo(0.25, within(1e-9));
    assertThat(MasteryCalculator.weight(answer(1, "MEDIUM", 0, "c"), NOW)).isEqualTo(0.8);
    assertThat(MasteryCalculator.weight(answer(1, "LOW", 0, "c"), NOW)).isEqualTo(0.5);
  }

  @Test
  void theScoreIsARecencyWeightedMean() {
    // A wrong answer today (weight 1) and a right one 14 days ago (weight 0.5): 0.5 / 1.5.
    Mastery m =
        only(List.of(answer(0, "HIGH", 0, "spring.tx"), answer(1, "HIGH", 14, "spring.tx")));
    assertThat(m.score()).isEqualTo(0.333);
    assertThat(m.weightSum()).isEqualTo(1.5);
    assertThat(m.evidenceCount()).isEqualTo(2);
    assertThat(m.band()).isEqualTo("NEEDS_REVIEW");
    assertThat(m.lastEvidenceAt()).isEqualTo(NOW);
  }

  @Test
  void disputedAnswersCarryNoWeight_AC_QZ_06() {
    Evidence disputed = new Evidence(UUID.randomUUID(), List.of("c"), 0, "HIGH", true, true, NOW);
    Mastery m = only(List.of(answer(1, "HIGH", 0, "c"), answer(1, "HIGH", 0, "c"), disputed));
    assertThat(m.score()).isEqualTo(1.0);
    assertThat(m.evidenceCount()).isEqualTo(2);
    assertThat(m.aiEvaluatedCount()).isZero();
    assertThat(m.band()).isEqualTo("STRONG");

    Mastery onlyDisputed = only(List.of(disputed));
    assertThat(onlyDisputed.score()).isNull();
    assertThat(onlyDisputed.evidenceCount()).isZero();
    assertThat(onlyDisputed.band()).isEqualTo("NOT_ENOUGH_DATA");
  }

  @Test
  void bandsAndTheirBoundaries() {
    assertThat(MasteryCalculator.band(0.49, 2, 2)).isEqualTo("NEEDS_REVIEW");
    assertThat(MasteryCalculator.band(0.5, 2, 2)).isEqualTo("DEVELOPING");
    assertThat(MasteryCalculator.band(0.79, 2, 2)).isEqualTo("DEVELOPING");
    assertThat(MasteryCalculator.band(0.8, 2, 2)).isEqualTo("STRONG");
    assertThat(MasteryCalculator.band(1.0, 1, 2)).isEqualTo("NOT_ENOUGH_DATA");
    assertThat(MasteryCalculator.band(1.0, 2, 0.99)).isEqualTo("NOT_ENOUGH_DATA");
    assertThat(MasteryCalculator.band(null, 0, 0)).isEqualTo("NOT_ENOUGH_DATA");
  }

  @Test
  void oneAnswerOrOnlyOldAnswersAreNotEnoughData() {
    assertThat(only(List.of(answer(1, "HIGH", 0, "c"))).band()).isEqualTo("NOT_ENOUGH_DATA");
    // Two answers from 6 weeks ago weigh 0.125 each: below the 1.0 total weight.
    Mastery old = only(List.of(answer(1, "HIGH", 42, "c"), answer(1, "HIGH", 42, "c")));
    assertThat(old.score()).isEqualTo(1.0);
    assertThat(old.band()).isEqualTo("NOT_ENOUGH_DATA");
    // Two LOW-confidence answers today weigh 1.0 in total: just enough.
    assertThat(only(List.of(answer(1, "LOW", 0, "c"), answer(0.5, "LOW", 0, "c"))).band())
        .isEqualTo("DEVELOPING");
  }

  @Test
  void anAnswerCountsForEachOfItsConceptsAndAiEvaluationsAreCounted() {
    Evidence ai =
        new Evidence(UUID.randomUUID(), List.of("a", "b"), 0.5, "MEDIUM", true, false, NOW);
    List<Mastery> all = MasteryCalculator.compute(List.of(ai, answer(1, "HIGH", 0, "a")), NOW);
    assertThat(all).extracting(Mastery::conceptKey).containsExactly("a", "b");
    assertThat(all.get(0).evidenceCount()).isEqualTo(2);
    assertThat(all.get(0).aiEvaluatedCount()).isEqualTo(1);
    assertThat(all.get(0).score()).isEqualTo(0.778); // (0.8·0.5 + 1·1) / 1.8
    assertThat(all.get(1).evidenceCount()).isEqualTo(1);
    assertThat(all.get(1).aiEvaluatedCount()).isEqualTo(1);
  }
}
