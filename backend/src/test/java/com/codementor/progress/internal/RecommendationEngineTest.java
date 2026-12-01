package com.codementor.progress.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.codementor.learning.Topics.ActivePath;
import com.codementor.learning.Topics.PathTopic;
import com.codementor.progress.internal.MasteryCalculator.Mastery;
import com.codementor.progress.internal.RecommendationEngine.Recommendation;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * P9-04: recommendation scoring, reason codes and templates (ASSESSMENT_ENGINE.md §7.1, FR-116).
 */
class RecommendationEngineTest {

  static final Instant NOW = Instant.parse("2026-12-01T12:00:00Z");
  static final UUID MODULE = UUID.randomUUID();
  final UUID a = UUID.randomUUID();
  final UUID b = UUID.randomUUID();
  final UUID c = UUID.randomUUID();
  final UUID d = UUID.randomUUID();

  static PathTopic topic(
      UUID id,
      String title,
      String status,
      String difficulty,
      String concept,
      List<UUID> prereqs,
      @Nullable Instant completedAt,
      int fanIn) {
    return new PathTopic(
        id,
        title,
        MODULE,
        "M",
        status,
        difficulty,
        false,
        false,
        List.of(concept),
        prereqs,
        completedAt,
        fanIn);
  }

  static Mastery mastery(String concept, double score, int answers, String band) {
    return new Mastery(concept, score, answers, answers, 0, band, NOW);
  }

  ActivePath path(String level, PathTopic... topics) {
    return new ActivePath(UUID.randomUUID(), level, List.of(topics));
  }

  @Test
  void theNextUnblockedTopicIsRecommendedWithTheFormulaComponents() {
    ActivePath p =
        path(
            "INTERMEDIATE",
            topic(a, "Beans", "COMPLETED", "BEGINNER", "spring.di", List.of(), NOW, 4),
            topic(
                b, "Transactions", "NOT_STARTED", "INTERMEDIATE", "spring.tx", List.of(a), null, 8),
            topic(c, "Caching", "NOT_STARTED", "ADVANCED", "spring.cache", List.of(b), null, 0));
    List<Recommendation> recs = RecommendationEngine.recommend(p, Map.of(), Map.of(), NOW);

    assertThat(recs).hasSize(1); // c is blocked and not next: nothing to say about it
    Recommendation r = recs.getFirst();
    assertThat(r.kind()).isEqualTo("NEXT_TOPIC");
    assertThat(r.topicId()).isEqualTo(b);
    assertThat(r.reasons())
        .extracting(RecommendationEngine.Reason::code)
        .containsExactly("NEXT_IN_PATH", "PREREQS_DONE");
    assertThat(r.components())
        .containsEntry("weakness", 0.0)
        .containsEntry("readiness", 1.0)
        .containsEntry("pathOrder", 1.0)
        .containsEntry("staleness", 0.0)
        .containsEntry("difficultyFit", 1.0)
        .containsEntry("centrality", 1.0);
    // 2·1 + 1·1 + 0.5·1 + 0.5·1
    assertThat(r.score()).isCloseTo(4.0, within(1e-9));
    assertThat(r.reasonText()).isEqualTo("Continue with “Transactions”: it's next in your path.");
  }

  @Test
  void aWeakConceptOutranksTheNextTopicAndIsExplainedWithItsFacts() {
    ActivePath p =
        path(
            "BEGINNER",
            topic(
                a, "Transactions", "IN_PROGRESS", "INTERMEDIATE", "spring.tx", List.of(), null, 0),
            topic(b, "Repositories", "NOT_STARTED", "BEGINNER", "spring.data", List.of(), null, 0));
    Map<String, Mastery> m = Map.of("spring.tx", mastery("spring.tx", 0.25, 3, "NEEDS_REVIEW"));
    List<Recommendation> recs = RecommendationEngine.recommend(p, m, Map.of(), NOW);

    assertThat(recs).extracting(Recommendation::kind).containsExactly("REVIEW_WEAK_CONCEPT");
    Recommendation weak = recs.getFirst();
    assertThat(weak.topicId()).isEqualTo(a);
    assertThat(weak.reasons().getFirst().facts())
        .containsEntry("concept", "spring.tx")
        .containsEntry("band", "NEEDS_REVIEW")
        .containsEntry("answers", 3);
    // 3·0.75 + 2·1 + 1·1 (first open topic) + 0.5·1 (intermediate ≤ beginner + 1)
    assertThat(weak.score()).isCloseTo(5.75, within(1e-9));
    assertThat(weak.reasonText())
        .isEqualTo("Review “Transactions”: your last 3 answers on it were mostly incorrect.");
    // b is the second open topic (pathOrder 0.8): not "next in path", no prerequisites to have
    // finished, so there is no honest reason to give and it isn't recommended.
  }

  @Test
  void strongOrUnknownConceptsAreNotWeaknesses() {
    ActivePath p =
        path("INTERMEDIATE", topic(a, "T", "IN_PROGRESS", "BEGINNER", "x", List.of(), null, 0));
    assertThat(
            RecommendationEngine.recommend(
                    p, Map.of("x", mastery("x", 0.9, 4, "STRONG")), Map.of(), NOW)
                .getFirst()
                .kind())
        .isEqualTo("NEXT_TOPIC");
    assertThat(
            RecommendationEngine.recommend(
                    p, Map.of("x", mastery("x", 0.0, 1, "NOT_ENOUGH_DATA")), Map.of(), NOW)
                .getFirst()
                .kind())
        .isEqualTo("NEXT_TOPIC");
  }

  @Test
  void aTopicCompletedAWeekAgoAndNotReviewedIsStale() {
    Instant nineDaysAgo = NOW.minus(Duration.ofDays(9));
    ActivePath p =
        path(
            "INTERMEDIATE",
            topic(a, "Beans", "COMPLETED", "BEGINNER", "spring.di", List.of(), nineDaysAgo, 0),
            topic(
                b, "Transactions", "NOT_STARTED", "INTERMEDIATE", "spring.tx", List.of(), null, 0));
    List<Recommendation> recs = RecommendationEngine.recommend(p, Map.of(), Map.of(), NOW);
    assertThat(recs).extracting(Recommendation::kind).contains("REVISIT_STALE_TOPIC");
    Recommendation stale =
        recs.stream().filter(r -> r.kind().equals("REVISIT_STALE_TOPIC")).findFirst().orElseThrow();
    assertThat(stale.reasons().getFirst().facts()).containsEntry("days", 9);
    assertThat(stale.reasonText())
        .isEqualTo("Revisit “Beans”: you finished it 9 days ago and haven't reviewed it since.");

    // Reviewed after completion, completed recently, or every concept STRONG: not stale.
    assertThat(
            RecommendationEngine.staleDays(
                p.topics().get(0), Map.of(), NOW.minus(Duration.ofDays(2)), NOW))
        .isNull();
    assertThat(
            RecommendationEngine.staleDays(
                topic(
                    a,
                    "B",
                    "COMPLETED",
                    "BEGINNER",
                    "spring.di",
                    List.of(),
                    NOW.minus(Duration.ofDays(6)),
                    0),
                Map.of(),
                null,
                NOW))
        .isNull();
    assertThat(
            RecommendationEngine.staleDays(
                p.topics().get(0),
                Map.of("spring.di", mastery("spring.di", 0.9, 3, "STRONG")),
                null,
                NOW))
        .isNull();
  }

  @Test
  void atMostThreeAndAtMostOnePerKind() {
    Instant old = NOW.minus(Duration.ofDays(30));
    ActivePath p =
        path(
            "ADVANCED",
            topic(a, "A", "COMPLETED", "BEGINNER", "a", List.of(), old, 0),
            topic(b, "B", "COMPLETED", "BEGINNER", "b", List.of(), old, 0),
            topic(c, "C", "IN_PROGRESS", "BEGINNER", "c", List.of(), null, 0),
            topic(d, "D", "IN_PROGRESS", "BEGINNER", "d", List.of(), null, 0));
    Map<String, Mastery> m =
        Map.of(
            "c", mastery("c", 0.2, 2, "NEEDS_REVIEW"),
            "d", mastery("d", 0.6, 2, "DEVELOPING"));
    List<Recommendation> recs = RecommendationEngine.recommend(p, m, Map.of(), NOW);
    assertThat(recs).hasSizeLessThanOrEqualTo(3);
    assertThat(recs).extracting(Recommendation::kind).doesNotHaveDuplicates();
    // The weakest concept wins its kind.
    assertThat(recs.stream().filter(r -> r.kind().equals("REVIEW_WEAK_CONCEPT")).findFirst())
        .get()
        .extracting(Recommendation::topicId)
        .isEqualTo(c);
  }

  @Test
  void difficultyFitAndReadinessFollowTheLevelAndPrerequisites() {
    PathTopic hard = topic(a, "Hard", "NOT_STARTED", "ADVANCED", "x", List.of(), null, 0);
    assertThat(
            RecommendationEngine.recommend(path("BEGINNER", hard), Map.of(), Map.of(), NOW)
                .getFirst()
                .components())
        .containsEntry("difficultyFit", 0.0);
    PathTopic p1 = topic(b, "P1", "COMPLETED", "BEGINNER", "p", List.of(), NOW, 0);
    PathTopic p2 = topic(c, "P2", "NOT_STARTED", "BEGINNER", "q", List.of(), null, 0);
    PathTopic half = topic(d, "Half", "NOT_STARTED", "BEGINNER", "r", List.of(b, c), null, 0);
    assertThat(RecommendationEngine.readiness(half, Map.of(b, p1, c, p2, d, half))).isEqualTo(0.5);
  }
}
