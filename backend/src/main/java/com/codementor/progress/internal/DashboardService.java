package com.codementor.progress.internal;

import com.codementor.learning.Topics;
import com.codementor.learning.Topics.ActivePath;
import com.codementor.learning.Topics.PathTopic;
import com.codementor.progress.internal.ProgressWeb.ContinueLearning;
import com.codementor.progress.internal.ProgressWeb.DashboardActivity;
import com.codementor.progress.internal.ProgressWeb.DashboardRecommendation;
import com.codementor.progress.internal.ProgressWeb.DashboardView;
import com.codementor.progress.internal.ProgressWeb.HistoryEntry;
import com.codementor.progress.internal.ProgressWeb.ProjectProgress;
import com.codementor.progress.internal.ProgressWeb.Recommendation;
import com.codementor.project.ProjectStatus;
import com.codementor.project.ProjectSummary;
import com.codementor.project.Projects;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;

/**
 * S1 Dashboard across projects (SCREEN_SPECIFICATION.md S1, API_CONTRACTS.md §9): continue
 * learning, up to 3 recommendations, topic progress per project (countable only) and the last 8
 * activities. Projects are ordered by your latest learning activity, then by when they were opened.
 */
@Service
class DashboardService {

  static final int MAX_PROJECTS = 20;
  static final int MAX_RECOMMENDATIONS = 3;
  static final int RECENT_ACTIVITY = 8;

  private final Projects projects;
  private final Topics topics;
  private final ProgressRepository repository;
  private final ProgressService progress;

  DashboardService(
      Projects projects, Topics topics, ProgressRepository repository, ProgressService progress) {
    this.projects = projects;
    this.topics = topics;
    this.repository = repository;
    this.progress = progress;
  }

  DashboardView dashboard(UUID userId) {
    Map<UUID, Instant> activity = repository.lastActivityByProject(userId);
    List<ProjectSummary> ready = new ArrayList<>();
    for (ProjectSummary p : projects.recent(MAX_PROJECTS))
      if (p.status() == ProjectStatus.READY || p.status() == ProjectStatus.PARTIAL) ready.add(p);
    // Stable sort: projects with learning activity first (latest first), then recently opened.
    ready.sort(
        Comparator.comparing(
            (ProjectSummary p) -> activity.getOrDefault(p.id(), Instant.EPOCH),
            Comparator.reverseOrder()));
    Map<UUID, ProjectSummary> byId = new LinkedHashMap<>();
    ready.forEach(p -> byId.put(p.id(), p));
    Map<UUID, ActivePath> paths = new LinkedHashMap<>();
    for (ProjectSummary p : ready)
      topics.activePath(p.id(), userId).ifPresent(a -> paths.put(p.id(), a));

    List<ProjectProgress> progressRows = new ArrayList<>();
    paths.forEach((id, path) -> {
      List<PathTopic> countable = path.topics().stream().filter(t -> !t.optional()).toList();
      int done = (int) countable.stream().filter(t -> t.status().equals("COMPLETED")).count();
      progressRows.add(new ProjectProgress(id, byId.get(id).name(), done, countable.size()));
    });

    return new DashboardView(
        continueLearning(userId, ready, byId, paths),
        recommendations(userId, paths, byId),
        progressRows,
        recentActivity(userId, byId));
  }

  private @Nullable ContinueLearning continueLearning(
      UUID userId,
      List<ProjectSummary> ready,
      Map<UUID, ProjectSummary> byId,
      Map<UUID, ActivePath> paths) {
    // 1. The lesson you opened most recently and haven't finished, if it's still in an active path.
    for (UUID[] pt : repository.recentLessonTopics(userId, 20)) {
      ActivePath path = paths.get(pt[0]);
      if (path == null) continue;
      Optional<PathTopic> t =
          path.topics().stream().filter(x -> x.topicId().equals(pt[1])).findFirst();
      if (t.isPresent() && t.get().status().equals("IN_PROGRESS"))
        return item(byId.get(pt[0]), "IN_PROGRESS", t.get());
    }
    // 2. The next open topic of the most recent project with a path.
    for (Map.Entry<UUID, ActivePath> e : paths.entrySet())
      for (PathTopic t : e.getValue().topics())
        if (t.status().equals("NOT_STARTED") || t.status().equals("IN_PROGRESS"))
          return item(byId.get(e.getKey()), "NEXT_TOPIC", t);
    // 3. No learning yet: suggest a path for the most recent ready project without one.
    for (ProjectSummary p : ready)
      if (!paths.containsKey(p.id()))
        return new ContinueLearning(p.id(), p.name(), "NO_PATH", null, null, null);
    return null;
  }

  private static ContinueLearning item(ProjectSummary p, String reason, PathTopic t) {
    return new ContinueLearning(p.id(), p.name(), reason, t.topicId(), t.title(), t.moduleTitle());
  }

  /** Round-robin across projects (most recent first) so one project doesn't take every slot. */
  private List<DashboardRecommendation> recommendations(
      UUID userId, Map<UUID, ActivePath> paths, Map<UUID, ProjectSummary> byId) {
    List<List<DashboardRecommendation>> perProject = new ArrayList<>();
    for (UUID id : paths.keySet()) {
      List<DashboardRecommendation> recs = new ArrayList<>();
      for (Recommendation r : progress.baseRecommendations(id, userId))
        recs.add(new DashboardRecommendation(id, byId.get(id).name(), r));
      if (!recs.isEmpty()) perProject.add(recs);
    }
    List<DashboardRecommendation> out = new ArrayList<>();
    for (int round = 0; out.size() < MAX_RECOMMENDATIONS; round++) {
      boolean any = false;
      for (List<DashboardRecommendation> recs : perProject)
        if (round < recs.size() && out.size() < MAX_RECOMMENDATIONS) {
          out.add(recs.get(round));
          any = true;
        }
      if (!any) break;
    }
    return out;
  }

  private List<DashboardActivity> recentActivity(UUID userId, Map<UUID, ProjectSummary> byId) {
    List<Map.Entry<UUID, HistoryEntry>> events = repository.recentEvents(userId, RECENT_ACTIVITY);
    List<HistoryEntry> titled = progress.titled(events.stream().map(Map.Entry::getValue).toList());
    List<DashboardActivity> out = new ArrayList<>();
    for (int i = 0; i < events.size(); i++) {
      UUID projectId = events.get(i).getKey();
      ProjectSummary p = byId.get(projectId);
      if (p == null) p = projects.summary(projectId).orElse(null);
      if (p != null) out.add(new DashboardActivity(projectId, p.name(), titled.get(i)));
    }
    return out;
  }
}
