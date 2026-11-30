package com.codementor.assessment.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.codementor.assessment.internal.QuizValidator.ExcerptRef;
import com.codementor.assessment.internal.QuizValidator.Generated;
import com.codementor.assessment.internal.QuizValidator.RubricItem;
import com.codementor.grounding.EvidenceBlock;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** ASSESSMENT_ENGINE §4.2 semantic validation (P8-04, AC-QZ-02). */
class QuizValidatorTest {

  static final Map<String, EvidenceBlock> EVIDENCE =
      Map.of(
          "E1",
          new EvidenceBlock(
              "E1",
              UUID.randomUUID(),
              "src/PetService.java",
              20,
              30,
              "SYMBOL",
              null,
              "anchor",
              "",
              10));

  static Generated mcq(String prompt, List<String> options, int key, String hint) {
    return new Generated(
        "MCQ",
        "beginner",
        prompt,
        options,
        key,
        null,
        null,
        null,
        null,
        null,
        hint,
        "Because [E1].",
        List.of("spring.tx"));
  }

  static final List<String> OPTS = List.of("It rolls back", "It commits", "It retries", "It logs");

  QuizValidator.Result run(Generated... q) {
    return QuizValidator.validate(
        List.of(q),
        EVIDENCE,
        Set.of("spring.tx", "jpa.entity"),
        "spring.tx",
        List.of("What does addPet persist first?"),
        Set.of(25));
  }

  @Test
  void validQuestionsPassAndConceptsAreKeptWithinTheTopic() {
    var r =
        run(
            new Generated(
                "MCQ",
                "beginner",
                "What happens on an exception in addPet?",
                OPTS,
                0,
                null,
                null,
                null,
                null,
                null,
                "Think about transactions.",
                "Because [E1].",
                List.of("spring.tx", "made.up")));
    assertThat(r.dropped()).isEmpty();
    assertThat(r.valid())
        .singleElement()
        .satisfies(v -> {
          assertThat(v.concepts()).containsExactly("spring.tx");
          assertThat(v.hint()).isEqualTo("Think about transactions.");
          assertThat(v.keyLengthBias()).isFalse();
        });
  }

  @Test
  void dropsUngroundedAndMalformedQuestions() {
    var r =
        run(
            mcq("Which is NOT a step?", OPTS, 0, "h"),
            mcq("What happens?", List.of("a", "b", "c"), 0, "h"),
            mcq("What happens here?", List.of("x", "y", "All of the above", "z"), 0, "h"),
            mcq("What happens there?", List.of("same", "Same!", "c", "d"), 0, "h"),
            mcq("What does addPet persist first?", OPTS, 0, "h"),
            new Generated(
                "CODE_READING",
                "beginner",
                "Which line saves?",
                OPTS,
                1,
                null,
                null,
                null,
                null,
                new ExcerptRef("E1", 10, 22),
                "h",
                "x",
                null),
            new Generated(
                "CODE_READING",
                "beginner",
                "Which line does it?",
                OPTS,
                1,
                null,
                null,
                null,
                null,
                new ExcerptRef("E9", 21, 22),
                "h",
                "x",
                null),
            new Generated(
                "DEBUGGING",
                "beginner",
                "What breaks if line 22 changes?",
                OPTS,
                1,
                null,
                null,
                null,
                null,
                new ExcerptRef("E1", 21, 22),
                "h",
                "x",
                null),
            new Generated(
                "EXPLANATION",
                "beginner",
                "Explain the transaction.",
                null,
                null,
                null,
                null,
                "Rolls back.",
                List.of(
                    new RubricItem("Says rollback", 2, false),
                    new RubricItem("Mentions annotation", 1, false)),
                null,
                "h",
                "x",
                null),
            new Generated(
                "SHORT_ANSWER",
                "beginner",
                "Name the annotation.",
                null,
                null,
                null,
                List.of(),
                "@Transactional",
                List.of(new RubricItem("Names it", 2, true), new RubricItem("Exact", 1, false)),
                null,
                "h",
                "x",
                null));
    assertThat(r.valid()).isEmpty();
    assertThat(r.dropped())
        .extracting(d -> d.substring(d.indexOf(": ") + 2))
        .containsExactly(
            "negation in the prompt",
            "needs exactly 4 options",
            "all/none of the above",
            "options aren't distinct",
            "duplicate prompt",
            "excerpt outside its evidence",
            "unknown evidence E9",
            "debugging question not about a known modification",
            "rubric without a critical criterion",
            "accepted answers need 1–5 entries of ≤ 60 characters");
  }

  @Test
  void aRevealingHintIsRemovedAndALongKeyIsFlagged() {
    var r =
        run(
            mcq(
                "What happens on failure?",
                List.of(
                    "The whole transaction is rolled back including both saves",
                    "Commit",
                    "Retry",
                    "Log"),
                0,
                "Remember: the whole transaction is rolled back including both saves."));
    assertThat(r.valid())
        .singleElement()
        .satisfies(v -> {
          assertThat(v.hint()).isNull();
          assertThat(v.keyLengthBias()).isTrue();
        });
    var debugging =
        run(
            new Generated(
                "DEBUGGING",
                "beginner",
                "What goes wrong after the change on line 25?",
                OPTS,
                0,
                null,
                null,
                null,
                null,
                new ExcerptRef("E1", 24, 26),
                "Look at line 25.",
                "x",
                null));
    assertThat(debugging.valid()).hasSize(1);
    var trueFalse =
        run(
            new Generated(
                "TRUE_FALSE",
                "beginner",
                "addPet runs in a transaction.",
                null,
                null,
                true,
                null,
                null,
                null,
                null,
                "h",
                "x",
                null));
    assertThat(trueFalse.valid()).hasSize(1);
  }
}
