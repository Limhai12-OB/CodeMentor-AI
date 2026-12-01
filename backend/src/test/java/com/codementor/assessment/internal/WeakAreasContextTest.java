package com.codementor.assessment.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.codementor.learning.Topics.Anchor;
import com.codementor.learning.Topics.TopicContext;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** P9-08 / FR-099: the weak-areas quiz context merges the covering topics fairly. */
class WeakAreasContextTest {

  static Anchor anchor(String path, boolean valid) {
    return new Anchor(UUID.randomUUID(), path, 1, 10, null, valid);
  }

  static TopicContext topic(
      String title,
      List<String> keys,
      List<String> labels,
      List<Anchor> anchors,
      List<String> objectives) {
    return new TopicContext(
        UUID.randomUUID(),
        UUID.randomUUID(),
        UUID.randomUUID(),
        true,
        title,
        null,
        "INTERMEDIATE",
        15,
        objectives,
        labels,
        keys,
        List.of(),
        anchors,
        false,
        "BEGINNER",
        "COMPLETED");
  }

  @Test
  void anchorsAreInterleavedAndTheWeakConceptsNameTheQuiz() {
    TopicContext tx =
        topic(
            "Transactions",
            List.of("spring.tx"),
            List.of("Transactions"),
            List.of(anchor("PetService.java", true), anchor("OwnerService.java", true)),
            List.of("Explain transactions", "Identify @Transactional"));
    TopicContext repo =
        topic(
            "Repositories",
            List.of("spring.data.repository"),
            List.of("Spring Data repositories"),
            List.of(anchor("Broken.java", false), anchor("PetRepository.java", true)),
            List.of("Explain repositories", "Explain transactions"));

    TopicContext merged =
        QuizGenerationJob.merged(List.of(tx, repo), List.of("spring.tx", "spring.data.repository"));

    // Each topic's first valid anchor comes before any topic's second (invalid ones are skipped).
    assertThat(merged.anchors())
        .extracting(Anchor::path)
        .containsExactly("PetService.java", "PetRepository.java", "OwnerService.java");
    assertThat(merged.conceptKeys()).containsExactly("spring.tx", "spring.data.repository");
    assertThat(merged.conceptLabels()).containsExactly("Transactions", "Spring Data repositories");
    assertThat(merged.title()).isEqualTo("your weak areas: Transactions, Spring Data repositories");
    assertThat(merged.objectives())
        .containsExactly("Explain transactions", "Identify @Transactional", "Explain repositories");
    assertThat(merged.learnerLevel()).isEqualTo("BEGINNER");
    assertThat(merged.prerequisiteTitles()).isEmpty();
  }
}
