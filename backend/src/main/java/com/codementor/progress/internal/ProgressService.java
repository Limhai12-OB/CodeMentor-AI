package com.codementor.progress.internal;

import com.codementor.assessment.AttemptHistory;
import com.codementor.assessment.GradedAnswers;
import com.codementor.learning.Topics;
import com.codementor.learning.Topics.ActivePath;
import com.codementor.learning.Topics.PathTopic;
import com.codementor.progress.internal.MasteryCalculator.Mastery;
import com.codementor.progress.internal.ProgressWeb.ConceptMastery;
import com.codementor.progress.internal.ProgressWeb.HistoryEntry;
import com.codementor.progress.internal.ProgressWeb.MasteryView;
import com.codementor.progress.internal.ProgressWeb.ModuleProgress;
import com.codementor.progress.internal.ProgressWeb.Overall;
import com.codementor.progress.internal.ProgressWeb.ProgressSummary;
import com.codementor.progress.internal.ProgressWeb.Reason;
import com.codementor.progress.internal.ProgressWeb.Recommendation;
import com.codementor.progress.internal.ProgressWeb.SessionView;
import com.codementor.progress.internal.ProgressWeb.Thresholds;
import com.codementor.project.ProjectSummary;
import com.codementor.project.Projects;
import com.codementor.shared.ApiException;
import com.codementor.shared.CursorPage;
import com.codementor.shared.ErrorCode;
import com.codementor.shared.LearningActivity;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Progress reads and the reset (API_CONTRACTS.md §9; FR-110–FR-118). */
@Service
class ProgressService {

  static final String DISCLAIMER =
      "Estimated from your quiz answers. AI-evaluated answers can be wrong.";

  private final ProgressRepository repository;
  private final Topics topics;
  private final GradedAnswers answers;
  private final AttemptHistory attempts;
  private final Projects projects;
  private final Clock clock;
  private final CoachNotes coach;

  ProgressService(
      ProgressRepository repository,
      Topics topics,
      GradedAnswers answers,
      AttemptHistory attempts,
      Projects projects,
      Clock clock,
      CoachNotes coach) {
    this.coach = coach;
    this.repository = repository;
    this.topics = topics;
    this.answers = answers;
    this.attempts = attempts;
    this.projects = projects;
    this.clock = clock;
  }

  ProjectSummary project(UUID projectId) {
    return projects
        .summary(projectId)
        .orElseThrow(() -> new ApiException(ErrorCode.PROJECT_NOT_FOUND, "Project not found."));
  }

  // ------------------------------------------------------------------------------ summary

  ProgressSummary summary(UUID projectId, UUID userId) {
    project(projectId);
    Instant now = clock.instant();
    var path = topics.activePath(projectId, userId);
    List<PathTopic> countable =
        path.map(p -> p.topics().stream().filter(t -> !t.optional()).toList()).orElse(List.of());
    int completed = (int) countable.stream().filter(t -> t.status().equals("COMPLETED")).count();
    Map<UUID, int[]> byModule = new LinkedHashMap<>();
    Map<UUID, String> moduleTitles = new LinkedHashMap<>();
    for (PathTopic t : countable) {
      moduleTitles.putIfAbsent(t.moduleId(), t.moduleTitle());
      int[] c = byModule.computeIfAbsent(t.moduleId(), k -> new int[2]);
      c[1]++;
      if (t.status().equals("COMPLETED")) c[0]++;
    }
    List<ModuleProgress> modules = new ArrayList<>();
    byModule.forEach(
        (id, c) -> modules.add(new ModuleProgress(id, moduleTitles.get(id), c[0], c[1])));
    int total = countable.size();
    return new ProgressSummary(
        path.map(ActivePath::pathId).orElse(null),
        new Overall(completed, total, total == 0 ? 0 : Math.round(100f * completed / total)),
        modules,
        attempts.quizzesTaken(projectId, userId),
        repository.lastActivity(projectId, userId).orElse(null),
        repository.activeSecondsSince(projectId, userId, now.minus(Duration.ofDays(7))));
  }

  // ------------------------------------------------------------------------------ mastery

  /** Computed from the current evidence on every read, so recency decay is always up to date. */
  Map<String, Mastery> masteryByConcept(UUID projectId, UUID userId) {
    Map<String, Mastery> out = new LinkedHashMap<>();
    for (Mastery m :
        MasteryCalculator.compute(answers.evidence(projectId, userId), clock.instant()))
      out.put(m.conceptKey(), m);
    return out;
  }

  MasteryView mastery(UUID projectId, UUID userId) {
    project(projectId);
    List<GradedAnswers.Evidence> evidence = answers.evidence(projectId, userId);
    Map<String, Mastery> byConcept = new LinkedHashMap<>();
    for (Mastery m : MasteryCalculator.compute(evidence, clock.instant()))
      byConcept.put(m.conceptKey(), m);
    Map<String, Integer> disputed = new HashMap<>();
    for (GradedAnswers.Evidence e : evidence)
      if (e.disputed()) for (String c : e.concepts()) disputed.merge(c, 1, Integer::sum);

    // Concepts of the active path first (path order), then any other concept with evidence.
    Map<String, List<UUID>> topicIds = new LinkedHashMap<>();
    topics
        .activePath(projectId, userId)
        .ifPresent(p -> {
          for (PathTopic t : p.topics())
            for (String c : t.conceptKeys())
              topicIds.computeIfAbsent(c, k -> new ArrayList<>()).add(t.topicId());
        });
    Set<String> keys = new java.util.LinkedHashSet<>(topicIds.keySet());
    keys.addAll(new TreeSet<>(byConcept.keySet()));
    keys.addAll(new TreeSet<>(disputed.keySet()));

    Map<String, String> labels = topics.conceptLabels();
    List<ConceptMastery> concepts = new ArrayList<>();
    for (String key : keys) {
      Mastery m = byConcept.get(key);
      concepts.add(
          new ConceptMastery(
              key,
              labels.getOrDefault(key, key),
              m == null ? "NOT_ENOUGH_DATA" : m.band(),
              m == null || m.score() == null ? null : Math.round(m.score() * 10) / 10.0,
              m == null ? 0 : m.evidenceCount(),
              m == null ? 0 : m.aiEvaluatedCount(),
              disputed.getOrDefault(key, 0),
              m == null ? null : m.lastEvidenceAt(),
              List.copyOf(topicIds.getOrDefault(key, List.of()))));
    }
    return new MasteryView(
        concepts, new Thresholds(0.8, 0.5, MasteryCalculator.MIN_ANSWERS), DISCLAIMER);
  }

  // ------------------------------------------------------------------------------ history

  CursorPage<HistoryEntry> history(
      UUID projectId, UUID userId, int limit, @Nullable String cursor, @Nullable String type) {
    project(projectId);
    if (type != null) {
      try {
        LearningActivity.Type.valueOf(type);
      } catch (IllegalArgumentException e) {
        throw new ApiException(ErrorCode.VALIDATION_FAILED, "Unknown history type: " + type + ".");
      }
    }
    CursorPage<HistoryEntry> page =
        repository.history(
            projectId,
            userId,
            limit,
            cursor == null ? null : CursorPage.Position.decode(cursor),
            type);
    return new CursorPage<>(titled(page.items()), page.nextCursor());
  }

  List<HistoryEntry> titled(List<HistoryEntry> entries) {
    Set<UUID> ids = new HashSet<>();
    for (HistoryEntry e : entries) if (e.topicId() != null) ids.add(e.topicId());
    Map<UUID, String> titles = topics.titles(ids);
    List<HistoryEntry> out = new ArrayList<>();
    for (HistoryEntry e : entries) {
      String topic = e.topicId() == null ? null : titles.get(e.topicId());
      out.add(
          new HistoryEntry(
              e.id(),
              e.type(),
              title(e.type(), e.payload(), topic),
              e.ref(),
              e.topicId(),
              e.sessionId(),
              e.payload(),
              e.createdAt()));
    }
    return out;
  }

  /** Readable history titles from the event's metadata (no learner text is stored). */
  static String title(String type, Map<String, Object> payload, @Nullable String topicTitle) {
    String topic = topicTitle == null ? "a topic" : "“" + topicTitle + "”";
    return switch (type) {
      case "LESSON_OPENED" -> "Opened the lesson " + topic;
      case "LESSON_COMPLETED" -> "Finished the lesson " + topic;
      case "EXPLANATION_REQUESTED" -> {
        String target = String.valueOf(payload.getOrDefault("targetType", ""));
        if (target.startsWith("CHAT")) yield "Asked the tutor a question";
        yield switch (target) {
          case "FILE" -> "Asked for an explanation of a file";
          case "SYMBOL" -> "Asked for an explanation of a symbol";
          case "RANGE" -> "Asked for an explanation of selected lines";
          case "CONCEPT" -> "Asked for an explanation of a concept";
          default -> "Asked for an explanation";
        };
      }
      case "QUIZ_ATTEMPTED" ->
          "GRADED".equals(payload.get("status"))
              ? "Quiz on " + topic + " graded"
              : "Submitted a quiz on " + topic + " (some answers wait for evaluation)";
      case "TOPIC_STATUS_CHANGED" -> {
        String to = String.valueOf(payload.getOrDefault("to", "")).toLowerCase(Locale.ROOT);
        yield switch (to) {
          case "completed" -> "Completed " + topic;
          case "in_progress" -> "Started " + topic;
          case "skipped" -> "Skipped " + topic;
          default -> "Reset " + topic + " to not started";
        };
      }
      case "PATH_GENERATED" -> {
        Object n = payload.get("topics");
        yield n == null
            ? "Generated a learning path"
            : "Generated a learning path (" + n + " topics)";
      }
      case "HINT_USED" -> "Used a hint in a quiz on " + topic;
      case "ANSWER_DISPUTED" ->
          Boolean.TRUE.equals(payload.get("disputed"))
              ? "Disputed a grade in a quiz on " + topic
              : "Withdrew a dispute in a quiz on " + topic;
      default -> type;
    };
  }

  CursorPage<SessionView> sessions(
      UUID projectId, UUID userId, int limit, @Nullable String cursor) {
    project(projectId);
    return repository.sessions(
        projectId, userId, limit, cursor == null ? null : CursorPage.Position.decode(cursor));
  }

  // ------------------------------------------------------------------------------ recommendations

  /** Project recommendations, with the optional coach note on the first one (AE §7.2). */
  List<Recommendation> recommendations(UUID projectId, UUID userId) {
    List<Recommendation> recs = baseRecommendations(projectId, userId);
    if (recs.isEmpty()) return recs;
    var path = topics.activePath(projectId, userId);
    String note =
        coach.note(
            projectId,
            recs,
            path.map(p -> p.topics().stream().map(PathTopic::title).toList()).orElse(List.of()));
    if (note == null) return recs;
    List<Recommendation> out = new ArrayList<>(recs);
    Recommendation first = out.getFirst();
    out.set(
        0,
        new Recommendation(
            first.kind(),
            first.topicId(),
            first.title(),
            first.reasons(),
            first.reasonText(),
            note));
    return out;
  }

  /** Recommendations without a coach note (the dashboard never generates one). */
  List<Recommendation> baseRecommendations(UUID projectId, UUID userId) {
    project(projectId);
    var path = topics.activePath(projectId, userId);
    if (path.isEmpty()) return List.of();
    List<Recommendation> out = new ArrayList<>();
    for (RecommendationEngine.Recommendation r :
        RecommendationEngine.recommend(
            path.get(),
            masteryByConcept(projectId, userId),
            repository.lastReviewed(projectId, userId),
            clock.instant())) {
      out.add(
          new Recommendation(
              r.kind(),
              r.topicId(),
              r.title(),
              r.reasons().stream().map(x -> new Reason(x.code(), x.facts())).toList(),
              r.reasonText(),
              null));
    }
    return out;
  }

  // ------------------------------------------------------------------------------ reset

  /**
   * FR-118: deletes topic statuses, mastery, attempts (answers and evaluations cascade), history
   * and sessions of the learner in the project, in one transaction. Paths, lessons and quizzes
   * stay.
   */
  @Transactional
  void reset(UUID projectId, UUID userId, String confirmName) {
    ProjectSummary p = project(projectId);
    if (!p.name().equals(confirmName)) {
      throw new ApiException(
          ErrorCode.CONFIRMATION_REQUIRED,
          "Type the project name to confirm the reset.",
          "Resetting removes your topic progress, quiz attempts, knowledge estimates and history"
              + " for this project. Paths, lessons and quizzes stay.",
          Map.of("expectedName", p.name()));
    }
    topics.resetProgress(projectId, userId);
    attempts.deleteAll(projectId, userId);
    repository.deleteAll(projectId, userId);
  }
}
