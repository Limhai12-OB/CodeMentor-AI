package com.codementor.progress.internal;

import com.codementor.assessment.GradedAnswers.Evidence;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.jspecify.annotations.Nullable;

/**
 * Mastery estimate per concept (ASSESSMENT_ENGINE.md §6, FR-114/115). Pure and deterministic.
 *
 * <p>Score: recency-weighted mean of the answer scores tagged with the concept. Weight = {@code
 * 0.5^(age_days/14)} × confidence weight (deterministic or HIGH 1, MEDIUM 0.8, LOW 0.5) × (disputed
 * ? 0 : 1). Bands: NOT_ENOUGH_DATA (fewer than 2 counted answers or total weight below 1.0),
 * NEEDS_REVIEW (&lt; 0.5), DEVELOPING (0.5 to &lt; 0.8), STRONG (≥ 0.8).
 */
final class MasteryCalculator {

  static final double HALF_LIFE_DAYS = 14;
  static final int MIN_ANSWERS = 2;
  static final double MIN_WEIGHT = 1.0;

  private MasteryCalculator() {}

  /**
   * @param score null when no answer carries weight
   * @param evidenceCount answers that count (disputed ones excluded)
   */
  record Mastery(
      String conceptKey,
      @Nullable Double score,
      double weightSum,
      int evidenceCount,
      int aiEvaluatedCount,
      String band,
      @Nullable Instant lastEvidenceAt) {}

  static List<Mastery> compute(List<Evidence> evidence, Instant now) {
    Map<String, List<Evidence>> byConcept = new TreeMap<>();
    for (Evidence e : evidence)
      for (String c : e.concepts()) byConcept.computeIfAbsent(c, k -> new ArrayList<>()).add(e);
    List<Mastery> out = new ArrayList<>();
    byConcept.forEach((concept, list) -> out.add(of(concept, list, now)));
    return out;
  }

  static Mastery of(String concept, List<Evidence> list, Instant now) {
    double weighted = 0;
    double weights = 0;
    int count = 0;
    int ai = 0;
    Instant last = null;
    for (Evidence e : list) {
      double w = weight(e, now);
      if (w <= 0) continue;
      weighted += w * e.score();
      weights += w;
      count++;
      if (e.aiEvaluated()) ai++;
      if (last == null || e.gradedAt().isAfter(last)) last = e.gradedAt();
    }
    Double score = weights > 0 ? round(weighted / weights, 3) : null;
    return new Mastery(
        concept, score, round(weights, 3), count, ai, band(score, count, weights), last);
  }

  static double weight(Evidence e, Instant now) {
    if (e.disputed()) return 0;
    double ageDays = Math.max(0, Duration.between(e.gradedAt(), now).toSeconds() / 86_400.0);
    return Math.pow(0.5, ageDays / HALF_LIFE_DAYS) * confidenceWeight(e.confidence());
  }

  static double confidenceWeight(String confidence) {
    return switch (confidence) {
      case "MEDIUM" -> 0.8;
      case "LOW" -> 0.5;
      default -> 1.0; // HIGH, and deterministic grades
    };
  }

  static String band(@Nullable Double score, int count, double weights) {
    if (score == null || count < MIN_ANSWERS || weights < MIN_WEIGHT) return "NOT_ENOUGH_DATA";
    if (score < 0.5) return "NEEDS_REVIEW";
    if (score < 0.8) return "DEVELOPING";
    return "STRONG";
  }

  private static double round(double v, int places) {
    double f = Math.pow(10, places);
    return Math.round(v * f) / f;
  }
}
