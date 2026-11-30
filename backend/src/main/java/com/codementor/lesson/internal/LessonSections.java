package com.codementor.lesson.internal;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * Lesson section parsing (LESSON_GENERATION.md §4.3): split on headings, match leniently
 * (case-insensitive, synonyms), parse "Q:/A:" self-checks. Pure.
 */
final class LessonSections {

  private LessonSections() {}

  /** One self-check question (ungraded). */
  record Check(String question, String answer) {}

  /** The parsed lesson (DATABASE_DESIGN §7.7 {@code sections}). */
  record Sections(
      @Nullable String concept,
      @Nullable String whyItExists,
      @Nullable String implementation,
      @Nullable String walkthrough,
      @Nullable String analogy,
      @Nullable String commonMistakes,
      @Nullable String summary,
      List<Check> knowledgeChecks) {

    /** Required sections that are missing or empty (§4.3 step 3). */
    List<String> missingRequired() {
      List<String> out = new ArrayList<>();
      if (blank(concept)) out.add("The concept");
      if (blank(implementation)) out.add("How this project implements it");
      if (blank(walkthrough)) out.add("Step-by-step walkthrough");
      if (blank(summary)) out.add("Summary");
      return out;
    }

    /** Optional parts to fill with the add-on call (§4.3 step 4). */
    List<String> missingOptional() {
      List<String> out = new ArrayList<>();
      if (blank(analogy)) out.add("analogy");
      if (blank(commonMistakes)) out.add("commonMistakes");
      if (knowledgeChecks.isEmpty()) out.add("knowledgeChecks");
      return out;
    }
  }

  private static final Pattern HEADING = Pattern.compile("(?m)^#{1,4}\\s+(.+?)\\s*:?\\s*$");
  private static final Pattern QA =
      Pattern.compile(
          "(?ims)^\\s*(?:[-*]\\s*|\\d+[.)]\\s*)?\\**Q\\**\\s*[:.]\\s*(.+?)\\s*$\\s*^\\s*(?:[-*]\\s*)?\\**A\\**\\s*[:.]\\s*(.+?)(?=^\\s*(?:[-*]\\s*|\\d+[.)]\\s*)?\\**Q\\**\\s*[:.]|\\z)");

  /** Canonical key for a heading, or null for unknown headings. */
  static @Nullable String key(String heading) {
    String h = heading.toLowerCase(Locale.ROOT).replaceAll("[*_`#]", "").strip();
    if (h.startsWith("the concept") || h.equals("concept") || h.startsWith("what is"))
      return "concept";
    if (h.startsWith("why it exists") || h.startsWith("why this exists") || h.startsWith("why"))
      return "whyItExists";
    if (h.startsWith("how this project implements")
        || h.startsWith("in your project")
        || h.startsWith("how it is implemented")
        || h.startsWith("implementation")
        || h.startsWith("how your project")) return "implementation";
    if (h.startsWith("step-by-step") || h.startsWith("step by step") || h.startsWith("walkthrough"))
      return "walkthrough";
    if (h.contains("analogy")) return "analogy";
    if (h.startsWith("common mistakes")
        || h.startsWith("mistakes")
        || h.startsWith("common pitfalls")
        || h.startsWith("pitfalls")) return "commonMistakes";
    if (h.startsWith("summary") || h.startsWith("key takeaways") || h.startsWith("takeaways"))
      return "summary";
    if (h.startsWith("check yourself")
        || h.startsWith("knowledge check")
        || h.startsWith("self-check")
        || h.startsWith("quick check")) return "checks";
    return null;
  }

  static Sections parse(String markdown) {
    Map<String, String> found = new LinkedHashMap<>();
    Matcher m = HEADING.matcher(markdown);
    String currentKey = null;
    int bodyStart = 0;
    while (m.find()) {
      if (currentKey != null)
        found.putIfAbsent(currentKey, markdown.substring(bodyStart, m.start()).strip());
      currentKey = key(m.group(1));
      bodyStart = m.end();
    }
    if (currentKey != null) found.putIfAbsent(currentKey, markdown.substring(bodyStart).strip());
    List<Check> checks = new ArrayList<>();
    String checksText = found.get("checks");
    if (checksText != null) {
      Matcher q = QA.matcher(checksText);
      while (q.find() && checks.size() < 5) {
        // "**Q:** text": the closing emphasis follows the colon.
        String question = q.group(1).replaceFirst("^[*_\\s]+", "").strip();
        String answer = q.group(2).replaceFirst("^[*_\\s]+", "").strip();
        if (!question.isEmpty() && !answer.isEmpty()) checks.add(new Check(question, answer));
      }
    }
    return new Sections(
        nonBlank(found.get("concept")),
        nonBlank(found.get("whyItExists")),
        nonBlank(found.get("implementation")),
        nonBlank(found.get("walkthrough")),
        nonBlank(found.get("analogy")),
        nonBlank(found.get("commonMistakes")),
        nonBlank(found.get("summary")),
        checks);
  }

  /** Words of prose, not counting code excerpts or citation markers (§4.3 step 7). */
  static int wordCount(String markdown) {
    String prose =
        markdown.replaceAll("(?s)(`{3,}).*?\\1", " ").replaceAll("\\{\\{[^}]*\\}\\}", " ");
    String t = prose.replaceAll("[#*_`>\\[\\]()|-]", " ").strip();
    return t.isEmpty() ? 0 : t.split("\\s+").length;
  }

  private static boolean blank(@Nullable String s) {
    return s == null || s.isBlank();
  }

  private static @Nullable String nonBlank(@Nullable String s) {
    return blank(s) ? null : s;
  }
}
