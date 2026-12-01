package com.codementor.progress.internal;

import com.codementor.learning.Topics.ActivePath;
import com.codementor.learning.Topics.PathTopic;
import com.codementor.progress.internal.MasteryCalculator.Mastery;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * Deterministic learning recommendations (ASSESSMENT_ENGINE.md §7.1, FR-116). Pure.
 *
 * <pre>
 * score = 3.0·weakness + 2.0·readiness + 1.0·pathOrder + 1.0·staleness + 0.5·difficultyFit + 0.5·centrality
 * </pre>
 *
 * Candidates are the active path's topics that aren't completed or skipped, plus completed topics
 * that have gone stale. The top 3 by score are returned, at most one per kind, each with reason
 * codes and the facts behind them; the text is rendered from templates, never generated.
 */
final class RecommendationEngine {

  static final int MAX = 3;
  static final int STALE_DAYS = 7;
  private static final Map<String, Integer> LEVEL =
      Map.of("BEGINNER", 0, "INTERMEDIATE", 1, "ADVANCED", 2);

  private RecommendationEngine() {}

  record Reason(String code, Map<String, Object> facts) {}

  /** One scored candidate; {@code components} are kept for tests and debugging. */
  record Recommendation(
      String kind,
      UUID topicId,
      String title,
      List<Reason> reasons,
      String reasonText,
      double score,
      Map<String, Double> components) {}

  /**
   * @param mastery current estimates by concept key
   * @param lastReviewed per topic, the latest lesson opening or quiz attempt (history)
   */
  static List<Recommendation> recommend(
      ActivePath path, Map<String, Mastery> mastery, Map<UUID, Instant> lastReviewed, Instant now) {
    List<PathTopic> topics = path.topics();
    Map<UUID, PathTopic> byId = new LinkedHashMap<>();
    topics.forEach(t -> byId.put(t.topicId(), t));
    int maxFanIn = topics.stream().mapToInt(PathTopic::anchorFanIn).max().orElse(0);
    int learnerLevel = LEVEL.getOrDefault(path.learnerLevel(), 1);

    // pathOrder: 1 for the next unblocked open topic, minus 0.2 per open topic after it.
    List<PathTopic> open = topics.stream().filter(t -> !done(t)).toList();
    int next = -1;
    for (int i = 0; i < open.size(); i++)
      if (readiness(open.get(i), byId) == 1.0) {
        next = i;
        break;
      }
    Map<UUID, Double> order = new LinkedHashMap<>();
    for (int i = 0; i < open.size(); i++)
      order.put(
          open.get(i).topicId(), next < 0 || i < next ? 0 : Math.max(0, 1 - 0.2 * (i - next)));

    List<Recommendation> all = new ArrayList<>();
    for (PathTopic t : topics) {
      Integer staleDays = staleDays(t, mastery, lastReviewed.get(t.topicId()), now);
      if (done(t) && staleDays == null) continue;

      List<Reason> reasons = new ArrayList<>();
      Mastery weakest = weakest(t, mastery);
      double weakness = weakest == null || weakest.score() == null ? 0 : 1 - weakest.score();
      double readiness = readiness(t, byId);
      double pathOrder = order.getOrDefault(t.topicId(), 0.0);
      double staleness = staleDays == null ? 0 : 1;
      double fit = LEVEL.getOrDefault(t.difficulty(), 1) <= learnerLevel + 1 ? 1 : 0;
      double centrality = maxFanIn == 0 ? 0 : (double) t.anchorFanIn() / maxFanIn;
      double score =
          3.0 * weakness
              + 2.0 * readiness
              + 1.0 * pathOrder
              + 1.0 * staleness
              + 0.5 * fit
              + 0.5 * centrality;

      String kind;
      if (staleDays != null) {
        kind = "REVISIT_STALE_TOPIC";
        reasons.add(new Reason("STALE", Map.of("days", staleDays)));
      } else if (weakness > 0) {
        kind = "REVIEW_WEAK_CONCEPT";
        reasons.add(
            new Reason(
                "WEAK_CONCEPT",
                Map.of(
                    "concept", weakest.conceptKey(),
                    "band", weakest.band(),
                    "answers", weakest.evidenceCount())));
      } else {
        kind = "NEXT_TOPIC";
      }
      if (pathOrder == 1.0) reasons.add(new Reason("NEXT_IN_PATH", Map.of()));
      if (!t.prerequisiteIds().isEmpty() && readiness == 1.0)
        reasons.add(new Reason("PREREQS_DONE", Map.of("count", t.prerequisiteIds().size())));
      if (kind.equals("NEXT_TOPIC") && reasons.isEmpty()) continue; // nothing to say about it

      Map<String, Double> components = new LinkedHashMap<>();
      components.put("weakness", weakness);
      components.put("readiness", readiness);
      components.put("pathOrder", pathOrder);
      components.put("staleness", staleness);
      components.put("difficultyFit", fit);
      components.put("centrality", centrality);
      all.add(
          new Recommendation(
              kind,
              t.topicId(),
              t.title(),
              List.copyOf(reasons),
              text(kind, t, reasons),
              score,
              components));
    }

    List<UUID> pathOrderIds = topics.stream().map(PathTopic::topicId).toList();
    all.sort(
        Comparator.comparingDouble(Recommendation::score)
            .reversed()
            .thenComparingInt(r -> pathOrderIds.indexOf(r.topicId())));
    List<Recommendation> out = new ArrayList<>();
    Set<String> kinds = new HashSet<>();
    for (Recommendation r : all) {
      if (out.size() == MAX) break;
      if (kinds.add(r.kind())) out.add(r);
    }
    return out;
  }

  static boolean done(PathTopic t) {
    return t.status().equals("COMPLETED") || t.status().equals("SKIPPED");
  }

  /** Completed (or skipped) prerequisites / all prerequisites; 1 when there are none. */
  static double readiness(PathTopic t, Map<UUID, PathTopic> byId) {
    if (t.prerequisiteIds().isEmpty()) return 1.0;
    long completed =
        t.prerequisiteIds().stream().map(byId::get).filter(p -> p != null && done(p)).count();
    return (double) completed / t.prerequisiteIds().size();
  }

  /** The topic's weakest concept with a NEEDS_REVIEW or DEVELOPING estimate, if any. */
  static @Nullable Mastery weakest(PathTopic t, Map<String, Mastery> mastery) {
    Mastery weakest = null;
    for (String c : t.conceptKeys()) {
      Mastery m = mastery.get(c);
      if (m == null || m.score() == null) continue;
      if (!m.band().equals("NEEDS_REVIEW") && !m.band().equals("DEVELOPING")) continue;
      if (weakest == null || m.score() < weakest.score()) weakest = m;
    }
    return weakest;
  }

  /**
   * Days since completion when the topic is stale: completed ≥ 7 days ago, not reviewed since, and
   * not every concept is STRONG. Otherwise null.
   */
  static @Nullable Integer staleDays(
      PathTopic t, Map<String, Mastery> mastery, @Nullable Instant lastReviewed, Instant now) {
    if (!t.status().equals("COMPLETED") || t.completedAt() == null) return null;
    long days = Duration.between(t.completedAt(), now).toDays();
    if (days < STALE_DAYS) return null;
    if (lastReviewed != null && lastReviewed.isAfter(t.completedAt())) return null;
    boolean allStrong =
        !t.conceptKeys().isEmpty()
            && t.conceptKeys().stream()
                .allMatch(c -> mastery.containsKey(c) && mastery.get(c).band().equals("STRONG"));
    return allStrong ? null : (int) days;
  }

  /** Reason text from templates (no generated text, no mastery claims). */
  static String text(String kind, PathTopic t, List<Reason> reasons) {
    return switch (kind) {
      case "REVIEW_WEAK_CONCEPT" -> {
        Map<String, Object> f = reasons.getFirst().facts();
        int n = ((Number) f.get("answers")).intValue();
        String how =
            f.get("band").equals("NEEDS_REVIEW") ? "were mostly incorrect" : "were partly correct";
        yield "Review “"
            + t.title()
            + "”: your last "
            + (n == 1 ? "answer" : n + " answers")
            + " on it "
            + (n == 1 ? how.replace("were", "was") : how)
            + ".";
      }
      case "REVISIT_STALE_TOPIC" ->
          "Revisit “"
              + t.title()
              + "”: you finished it "
              + reasons.getFirst().facts().get("days")
              + " days ago and haven't reviewed it since.";
      default ->
          reasons.stream().anyMatch(r -> r.code().equals("NEXT_IN_PATH"))
              ? "Continue with “" + t.title() + "”: it's next in your path."
              : "Start “" + t.title() + "”: its prerequisites are done.";
    };
  }
}
