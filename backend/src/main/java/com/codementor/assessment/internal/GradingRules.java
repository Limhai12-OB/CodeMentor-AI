package com.codementor.assessment.internal;

import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * Deterministic grading (ASSESSMENT_ENGINE.md §5; FR-095, FR-096, FR-102): objective keys,
 * short-answer positive match, free-text pre-checks, rubric score aggregation and confidence. Pure:
 * the model only ever supplies criterion judgements; every score is computed here.
 */
final class GradingRules {

  private GradingRules() {}

  /** A learner answer (exactly one field set, matching the question's answer format). */
  @io.swagger.v3.oas.annotations.media.Schema(name = "AnswerInput")
  record AnswerInput(
      @Nullable Integer selectedIndex, @Nullable Boolean booleanAnswer, @Nullable String text) {}

  record RubricCriterion(String id, String criterion, int weight, boolean critical) {}

  record Judgement(String id, String judgement, String reason, @Nullable String quote) {}

  record Aggregate(double raw, double score) {}

  static final double HIGH_THRESHOLD = 0.80;
  static final double LOW_THRESHOLD = 0.40;
  static final double BORDERLINE = 0.15;
  static final int MAX_ANSWER_CHARS = 2_000;

  /** Whether the input has the one field the format needs. */
  static boolean matchesFormat(String answerFormat, AnswerInput a) {
    int set =
        (a.selectedIndex() != null ? 1 : 0)
            + (a.booleanAnswer() != null ? 1 : 0)
            + (a.text() != null ? 1 : 0);
    if (set != 1) return false;
    return switch (answerFormat) {
      case "CHOICE" ->
          a.selectedIndex() != null && a.selectedIndex() >= 0 && a.selectedIndex() <= 3;
      case "BOOLEAN" -> a.booleanAnswer() != null;
      default -> a.text() != null && a.text().length() <= MAX_ANSWER_CHARS;
    };
  }

  /** Objective score: 1 if the choice or boolean equals the key, else 0 (FR-095). */
  static double objective(
      @Nullable AnswerInput a, @Nullable Integer correctIndex, @Nullable Boolean correctBoolean) {
    if (a == null) return 0;
    if (correctIndex != null) return correctIndex.equals(a.selectedIndex()) ? 1 : 0;
    if (correctBoolean != null) return correctBoolean.equals(a.booleanAnswer()) ? 1 : 0;
    return 0;
  }

  private static final Pattern NON_WORD = Pattern.compile("[^\\p{L}\\p{N}@#.+_-]+");
  private static final Set<String> ARTICLES = Set.of("a", "an", "the");

  /**
   * Normalised form for short answers: lower case, punctuation and backticks removed, leading
   * articles and trailing parentheses/periods dropped, whitespace collapsed.
   */
  static String normalizeShort(String s) {
    String t = s.strip().toLowerCase(Locale.ROOT).replace("`", "");
    t = t.replaceAll("\\(\\s*\\)$", "");
    t = NON_WORD.matcher(t).replaceAll(" ").strip();
    while (t.endsWith(".")) t = t.substring(0, t.length() - 1).strip();
    String[] words = t.split(" ");
    if (words.length > 1 && ARTICLES.contains(words[0])) t = t.substring(words[0].length()).strip();
    return t.replaceAll("\\s+", " ");
  }

  /**
   * §5.1: a short answer equal (after normalisation) to an accepted answer scores 1,
   * deterministically.
   */
  static boolean shortAnswerMatches(@Nullable String text, List<String> accepted) {
    if (text == null || text.isBlank()) return false;
    String n = normalizeShort(text);
    if (n.isEmpty()) return false;
    for (String a : accepted) if (normalizeShort(a).equals(n)) return true;
    return false;
  }

  /**
   * §5.1 pre-checks for free text: empty, under 3 words, or a copy of the question score 0 without
   * an LLM call. Returns the reason, or null when the answer goes to rubric grading.
   */
  static @Nullable String precheck(@Nullable String text, String prompt, String type) {
    if (text == null || text.isBlank()) return "EMPTY";
    String t = text.strip();
    // A short answer is legitimately one or two words; the length rule applies to explanations.
    if (!type.equals("SHORT_ANSWER") && QuizValidator.words(t) < 3) return "TOO_SHORT";
    if (QuizValidator.jaccard(t, prompt) > 0.9) return "COPIES_QUESTION";
    return null;
  }

  static double value(String judgement) {
    return switch (judgement) {
      case "MET" -> 1;
      case "PARTIAL" -> 0.5;
      default -> 0;
    };
  }

  /** §5.3. Judgements must cover each criterion exactly once (checked by {@link #complete}). */
  static Aggregate aggregate(List<RubricCriterion> rubric, List<Judgement> judgements) {
    double sum = 0;
    double weights = 0;
    boolean criticalMissed = false;
    for (RubricCriterion c : rubric) {
      Judgement j = judgements.stream().filter(x -> x.id().equals(c.id())).findFirst().orElse(null);
      double v = j == null ? 0 : value(j.judgement());
      sum += c.weight() * v;
      weights += c.weight();
      if (c.critical() && (j == null || j.judgement().equals("NOT_MET"))) criticalMissed = true;
    }
    double raw = weights == 0 ? 0 : sum / weights;
    double score;
    if (raw >= HIGH_THRESHOLD && !criticalMissed) score = 1;
    else if (raw >= LOW_THRESHOLD) score = 0.5;
    else score = 0;
    return new Aggregate(round3(raw), score);
  }

  /** Every rubric criterion judged exactly once, and nothing else. */
  static boolean complete(List<RubricCriterion> rubric, List<Judgement> judgements) {
    if (judgements.size() != rubric.size()) return false;
    for (RubricCriterion c : rubric) {
      if (judgements.stream().filter(j -> j.id().equals(c.id())).count() != 1) return false;
    }
    return true;
  }

  /** §5.4 borderline: raw within 0.15 of a threshold, or PARTIAL on a critical criterion. */
  static boolean borderline(List<RubricCriterion> rubric, List<Judgement> judgements, double raw) {
    if (Math.abs(raw - HIGH_THRESHOLD) < BORDERLINE || Math.abs(raw - LOW_THRESHOLD) < BORDERLINE)
      return true;
    for (RubricCriterion c : rubric) {
      if (!c.critical()) continue;
      for (Judgement j : judgements)
        if (j.id().equals(c.id()) && j.judgement().equals("PARTIAL")) return true;
    }
    return false;
  }

  /** Answer length far from the model answer's (< 25% or > 400%) lowers confidence (§5.4). */
  static boolean unusualLength(String answer, @Nullable String modelAnswer) {
    if (modelAnswer == null || modelAnswer.isBlank()) return false;
    double ratio = (double) answer.strip().length() / modelAnswer.strip().length();
    return ratio < 0.25 || ratio > 4.0;
  }

  /**
   * §5.4: HIGH if not borderline; MEDIUM if borderline and the second opinion agrees; LOW if it
   * disagrees or the length is unusual. {@code second} is null when no second opinion was taken.
   */
  static String confidence(
      boolean borderline, @Nullable Double first, @Nullable Double second, boolean unusualLength) {
    if (second != null && first != null && !second.equals(first)) return "LOW";
    if (unusualLength) return "LOW";
    if (!borderline) return "HIGH";
    return "MEDIUM";
  }

  /** The attempt score: mean question score once nothing is pending; null otherwise. */
  static @Nullable BigDecimal attemptScore(List<@Nullable Double> scores) {
    if (scores.isEmpty() || scores.stream().anyMatch(s -> s == null)) return null;
    double sum = 0;
    for (Double s : scores) sum += s;
    return BigDecimal.valueOf(round3(sum / scores.size()));
  }

  /** FR-058: a quiz passed with at least 70% completes its topic. */
  static boolean passes(@Nullable BigDecimal score) {
    return score != null && score.compareTo(new BigDecimal("0.70")) >= 0;
  }

  static double round3(double d) {
    return Math.round(d * 1000) / 1000.0;
  }
}
