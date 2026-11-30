package com.codementor.assessment.internal;

import com.codementor.grounding.EvidenceBlock;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/** Deterministic semantic validation of generated questions (ASSESSMENT_ENGINE.md §4.2). Pure. */
final class QuizValidator {

  private QuizValidator() {}

  // ---------------------------------------------------------------- generated (model) shapes

  record RubricItem(String criterion, int weight, boolean critical) {}

  record ExcerptRef(String evidence, int startLine, int endLine) {}

  /** One question as the model returns it (quiz-generate.schema.json). */
  record Generated(
      String type,
      String difficulty,
      String prompt,
      @Nullable List<String> options,
      @Nullable Integer correctIndex,
      @Nullable Boolean correctBoolean,
      @Nullable List<String> accepted,
      @Nullable String modelAnswer,
      @Nullable List<RubricItem> rubric,
      @Nullable ExcerptRef excerpt,
      @Nullable String hint,
      String explanation,
      @Nullable List<String> concepts) {}

  record GeneratedQuiz(List<Generated> questions) {}

  /** A question that passed validation, with what it was resolved to. */
  record Valid(
      Generated q,
      @Nullable EvidenceBlock excerptBlock,
      @Nullable String hint,
      List<String> concepts,
      boolean keyLengthBias) {}

  record Result(List<Valid> valid, List<String> dropped) {}

  static final Set<String> MCQ_LIKE = Set.of("MCQ", "CODE_READING");
  static final Set<String> FREE_TEXT = Set.of("EXPLANATION", "SHORT_ANSWER");
  private static final Pattern NEGATION = Pattern.compile("\\b(NOT|EXCEPT)\\b");
  private static final Pattern ALL_NONE = Pattern.compile("(?i)\\b(all|none) of the above\\b");

  /** Whether a question is graded objectively (by code). */
  static boolean objective(Generated q) {
    return MCQ_LIKE.contains(q.type())
        || q.type().equals("TRUE_FALSE")
        || q.type().equals("DEBUGGING") && q.options() != null;
  }

  /**
   * §4.2 checks. {@code previousPrompts}: prompts of the topic's last 2 quizzes (duplicate check).
   * {@code mutationLines}: lines that have a deterministic mutation (DEBUGGING must reference one).
   */
  static Result validate(
      List<Generated> questions,
      Map<String, EvidenceBlock> evidence,
      Set<String> topicConcepts,
      String primaryConcept,
      List<String> previousPrompts,
      Set<Integer> mutationLines) {
    List<Valid> valid = new ArrayList<>();
    List<String> dropped = new ArrayList<>();
    List<String> seen = new ArrayList<>(previousPrompts);
    for (Generated q : questions) {
      String why = problem(q, evidence, mutationLines);
      if (why == null && seen.stream().anyMatch(p -> jaccard(p, q.prompt()) > 0.7))
        why = "duplicate prompt";
      if (why != null) {
        dropped.add(q.type() + ": " + why);
        continue;
      }
      seen.add(q.prompt());
      EvidenceBlock block = q.excerpt() == null ? null : evidence.get(q.excerpt().evidence());
      String hint =
          q.hint() == null || q.hint().isBlank() || q.hint().length() > 200 || revealsAnswer(q)
              ? null
              : q.hint().strip();
      Set<String> concepts = new LinkedHashSet<>();
      if (q.concepts() != null)
        for (String c : q.concepts()) if (topicConcepts.contains(c)) concepts.add(c);
      if (concepts.isEmpty()) concepts.add(primaryConcept);
      valid.add(new Valid(q, block, hint, List.copyOf(concepts), keyLengthBias(q)));
    }
    return new Result(valid, dropped);
  }

  static @Nullable String problem(
      Generated q, Map<String, EvidenceBlock> evidence, Set<Integer> mutationLines) {
    if (q.prompt() == null || q.prompt().isBlank()) return "empty prompt";
    if (NEGATION.matcher(q.prompt()).find()) return "negation in the prompt";
    if (q.explanation() == null || q.explanation().isBlank()) return "no explanation";
    if (q.excerpt() != null) {
      EvidenceBlock b = evidence.get(q.excerpt().evidence());
      if (b == null) return "unknown evidence " + q.excerpt().evidence();
      if (q.excerpt().startLine() > q.excerpt().endLine()
          || q.excerpt().startLine() < b.startLine()
          || q.excerpt().endLine() > b.endLine()) {
        return "excerpt outside its evidence";
      }
    }
    boolean mcq =
        MCQ_LIKE.contains(q.type()) || q.type().equals("DEBUGGING") && q.options() != null;
    if (q.type().equals("CODE_READING") && q.excerpt() == null)
      return "code question without an excerpt";
    if (q.type().equals("DEBUGGING")) {
      if (q.excerpt() == null) return "debugging question without an excerpt";
      int a = q.excerpt().startLine();
      int b = q.excerpt().endLine();
      if (mutationLines.stream().noneMatch(l -> l >= a && l <= b))
        return "debugging question not about a known modification";
    }
    if (mcq) {
      if (q.options() == null || q.options().size() != 4) return "needs exactly 4 options";
      Set<String> distinct = new HashSet<>();
      for (String o : q.options()) {
        if (o == null || o.isBlank()) return "empty option";
        if (ALL_NONE.matcher(o).find()) return "all/none of the above";
        distinct.add(normalize(o));
      }
      if (distinct.size() != 4) return "options aren't distinct";
      if (q.correctIndex() == null || q.correctIndex() < 0 || q.correctIndex() > 3)
        return "answer key out of range";
    }
    if (q.type().equals("TRUE_FALSE") && q.correctBoolean() == null) return "no true/false key";
    boolean freeText =
        FREE_TEXT.contains(q.type()) || q.type().equals("DEBUGGING") && q.options() == null;
    if (freeText) {
      List<RubricItem> r = q.rubric();
      if (r == null || r.size() < 2 || r.size() > 4) return "rubric needs 2–4 criteria";
      if (r.stream()
          .anyMatch(i ->
              i.weight() < 1 || i.weight() > 3 || i.criterion() == null || i.criterion().isBlank()))
        return "invalid rubric weight";
      if (r.stream().noneMatch(RubricItem::critical)) return "rubric without a critical criterion";
      if (q.modelAnswer() == null || q.modelAnswer().isBlank() || words(q.modelAnswer()) > 120)
        return "model answer missing or over 120 words";
    }
    if (q.type().equals("SHORT_ANSWER")) {
      List<String> a = q.accepted();
      if (a == null
          || a.isEmpty()
          || a.size() > 5
          || a.stream().anyMatch(x -> x == null || x.isBlank() || x.length() > 60)) {
        return "accepted answers need 1–5 entries of ≤ 60 characters";
      }
    }
    return null;
  }

  /**
   * The hint contains the correct option (normalised substring), so it would give the answer away.
   */
  static boolean revealsAnswer(Generated q) {
    if (q.hint() == null) return false;
    String hint = normalize(q.hint());
    if (q.options() != null
        && q.correctIndex() != null
        && q.correctIndex() >= 0
        && q.correctIndex() < q.options().size()) {
      String key = normalize(q.options().get(q.correctIndex()));
      if (key.length() >= 3 && hint.contains(key)) return true;
    }
    if (q.accepted() != null)
      for (String a : q.accepted())
        if (normalize(a).length() >= 3 && hint.contains(normalize(a))) return true;
    return false;
  }

  /**
   * Correct option more than twice as long as the mean distractor (flag for targeted regeneration).
   */
  static boolean keyLengthBias(Generated q) {
    if (q.options() == null || q.options().size() != 4 || q.correctIndex() == null) return false;
    double distractors = 0;
    for (int i = 0; i < 4; i++)
      if (i != q.correctIndex()) distractors += q.options().get(i).length();
    distractors /= 3;
    return q.options().get(q.correctIndex()).length() > 2 * Math.max(1, distractors);
  }

  static double jaccard(String a, String b) {
    Set<String> x = tokens(a);
    Set<String> y = tokens(b);
    if (x.isEmpty() && y.isEmpty()) return 1;
    Set<String> inter = new HashSet<>(x);
    inter.retainAll(y);
    Set<String> union = new HashSet<>(x);
    union.addAll(y);
    return (double) inter.size() / union.size();
  }

  private static Set<String> tokens(String s) {
    Set<String> out = new HashSet<>();
    for (String t : s.toLowerCase(Locale.ROOT).split("[^a-z0-9@_]+"))
      if (t.length() > 1) out.add(t);
    return out;
  }

  static String normalize(String s) {
    return s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9@]+", " ").strip();
  }

  static int words(String s) {
    String t = s.strip();
    return t.isEmpty() ? 0 : t.split("\\s+").length;
  }
}
