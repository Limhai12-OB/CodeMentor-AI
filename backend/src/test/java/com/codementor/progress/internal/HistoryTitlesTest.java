package com.codementor.progress.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.junit.jupiter.api.Test;

/** P9-05: history titles are rendered from metadata only (no learner text is stored). */
class HistoryTitlesTest {

  @Test
  void everyEventTypeHasAReadableTitle() {
    assertThat(ProgressService.title("LESSON_OPENED", Map.of(), "Transactions"))
        .isEqualTo("Opened the lesson “Transactions”");
    assertThat(ProgressService.title("LESSON_COMPLETED", Map.of(), null))
        .isEqualTo("Finished the lesson a topic");
    assertThat(ProgressService.title("EXPLANATION_REQUESTED", Map.of("targetType", "SYMBOL"), null))
        .isEqualTo("Asked for an explanation of a symbol");
    assertThat(
            ProgressService.title("EXPLANATION_REQUESTED", Map.of("targetType", "CHAT_FILE"), null))
        .isEqualTo("Asked the tutor a question");
    assertThat(ProgressService.title("QUIZ_ATTEMPTED", Map.of("status", "GRADED"), "T"))
        .isEqualTo("Quiz on “T” graded");
    assertThat(ProgressService.title("QUIZ_ATTEMPTED", Map.of("status", "PARTIALLY_PENDING"), "T"))
        .isEqualTo("Submitted a quiz on “T” (some answers wait for evaluation)");
    assertThat(ProgressService.title("TOPIC_STATUS_CHANGED", Map.of("to", "COMPLETED"), "T"))
        .isEqualTo("Completed “T”");
    assertThat(ProgressService.title("TOPIC_STATUS_CHANGED", Map.of("to", "IN_PROGRESS"), "T"))
        .isEqualTo("Started “T”");
    assertThat(ProgressService.title("TOPIC_STATUS_CHANGED", Map.of("to", "NOT_STARTED"), "T"))
        .isEqualTo("Reset “T” to not started");
    assertThat(ProgressService.title("PATH_GENERATED", Map.of("topics", 12), null))
        .isEqualTo("Generated a learning path (12 topics)");
    assertThat(ProgressService.title("HINT_USED", Map.of(), "T"))
        .isEqualTo("Used a hint in a quiz on “T”");
    assertThat(ProgressService.title("ANSWER_DISPUTED", Map.of("disputed", true), "T"))
        .isEqualTo("Disputed a grade in a quiz on “T”");
    assertThat(ProgressService.title("ANSWER_DISPUTED", Map.of("disputed", false), "T"))
        .isEqualTo("Withdrew a dispute in a quiz on “T”");
  }
}
