package com.codementor.lesson.internal;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** LESSON_GENERATION §4.3 parsing: lenient headings, required/optional sections, Q/A checks. */
class LessonSectionsTest {

  static final String FULL =
      """
      ## The Concept
      Transactions group work.
      ## Why it exists in this project
      Pets and owners change together [E1].
      ### In your project:
      {{cite:x}}
      ```java
      @Transactional
      ```
      ## Step-by-step walkthrough
      1. Find the owner.
      ## Real-world analogy
      Like a bank transfer.
      ## Common mistakes
      - Calling it from the same class.
      ## Key takeaways
      - All or nothing.
      ## Check yourself
      Q: What does @Transactional do?
      A: It runs the method in one transaction [E1].
      **Q:** Why here?
      **A:** Two saves must succeed together.
      """;

  @Test
  void parsesEverySectionWithSynonymsAndChecks() {
    var s = LessonSections.parse(FULL);
    assertThat(s.concept()).isEqualTo("Transactions group work.");
    assertThat(s.implementation()).contains("@Transactional");
    assertThat(s.summary()).isEqualTo("- All or nothing.");
    assertThat(s.missingRequired()).isEmpty();
    assertThat(s.missingOptional()).isEmpty();
    assertThat(s.knowledgeChecks())
        .extracting(LessonSections.Check::question)
        .containsExactly("What does @Transactional do?", "Why here?");
    assertThat(s.knowledgeChecks().get(1).answer()).isEqualTo("Two saves must succeed together.");
  }

  @Test
  void reportsMissingRequiredAndOptionalParts() {
    var s =
        LessonSections.parse(
            "## The concept\nX.\n## Summary\n- y\n## Check yourself\nNo questions here.");
    assertThat(s.missingRequired())
        .containsExactly("How this project implements it", "Step-by-step walkthrough");
    assertThat(s.missingOptional()).containsExactly("analogy", "commonMistakes", "knowledgeChecks");
    assertThat(LessonSections.parse("just prose").missingRequired()).hasSize(4);
  }

  @Test
  void wordCountIgnoresCodeAndMarkers() {
    assertThat(
            LessonSections.wordCount(
                "One two three\n```java\nint a = 1; int b = 2;\n```\n{{cite:abc:1-2}} four"))
        .isEqualTo(4);
  }
}
