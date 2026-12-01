package com.codementor.progress.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

/** P9-09: coach note validation (ASSESSMENT_ENGINE.md §7.2). */
class CoachNotesTest {

  static final List<String> RECOMMENDED = List.of("Transactions in PetService", "Repositories");
  static final List<String> PATH =
      List.of("Transactions in PetService", "Repositories", "REST Controllers", "Entity Mapping");

  @Test
  void aNoteAboutTheRecommendedTopicsIsKept() {
    assertThat(
            CoachNotes.valid(
                "  Revisit Transactions in PetService first, then move on to Repositories.  ",
                RECOMMENDED,
                PATH))
        .isEqualTo("Revisit Transactions in PetService first, then move on to Repositories.");
  }

  @Test
  void masteryClaimsAreRejected() {
    for (String note :
        List.of(
            "You have mastered Repositories, so review Transactions in PetService.",
            "Become an expert in Repositories.",
            "Your answers were perfect; keep going with Repositories.",
            "Mastery of Transactions in PetService comes with practice."))
      assertThat(CoachNotes.valid(note, RECOMMENDED, PATH)).as(note).isNull();
  }

  @Test
  void topicsOutsideTheRecommendationsAreRejected() {
    assertThat(
            CoachNotes.valid(
                "Review Repositories, then look at REST Controllers.", RECOMMENDED, PATH))
        .isNull();
    assertThat(CoachNotes.valid("Try entity mapping next.", RECOMMENDED, PATH)).isNull();
  }

  @Test
  void emptyOrOverlongNotesAreRejected() {
    assertThat(CoachNotes.valid("   ", RECOMMENDED, PATH)).isNull();
    assertThat(CoachNotes.valid(null, RECOMMENDED, PATH)).isNull();
    assertThat(CoachNotes.valid("Review Repositories. " + "x".repeat(240), RECOMMENDED, PATH))
        .isNull();
  }
}
