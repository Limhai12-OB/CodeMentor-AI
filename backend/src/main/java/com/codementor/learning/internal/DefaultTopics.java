package com.codementor.learning.internal;

import com.codementor.learning.Topics;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
class DefaultTopics implements Topics {

  private static final Map<String, Integer> RANK =
      Map.of("NOT_STARTED", 0, "SKIPPED", 0, "IN_PROGRESS", 1, "COMPLETED", 2);

  private final LearningRepository repository;
  private final ConceptCatalogue catalogue;
  private final TopicProgressWriter progress;

  DefaultTopics(
      LearningRepository repository, ConceptCatalogue catalogue, TopicProgressWriter progress) {
    this.repository = repository;
    this.catalogue = catalogue;
    this.progress = progress;
  }

  @Override
  public Optional<ActivePath> activePath(UUID projectId, UUID userId) {
    Optional<UUID> pathId = repository.activePathId(projectId, userId);
    if (pathId.isEmpty()) return Optional.empty();
    Map<UUID, String> moduleTitles = new LinkedHashMap<>();
    repository.modules(pathId.get()).forEach(m -> moduleTitles.put(m.id(), m.title()));
    Map<UUID, LearningRepository.TopicFacts> facts = repository.topicFacts(pathId.get(), userId);
    List<PathTopic> topics = new ArrayList<>();
    for (LearningRepository.TopicRow t : repository.topics(pathId.get(), userId)) {
      var f = facts.get(t.id());
      List<String> concepts =
          f == null || f.concepts().isEmpty() ? List.of(t.concept()) : f.concepts();
      topics.add(
          new PathTopic(
              t.id(),
              t.title(),
              t.moduleId(),
              moduleTitles.getOrDefault(t.moduleId(), ""),
              t.status(),
              t.difficulty(),
              t.optional(),
              t.generalConcept(),
              concepts,
              t.prerequisites(),
              f == null ? null : f.completedAt(),
              f == null ? 0 : f.anchorFanIn()));
    }
    String level =
        repository
            .profile(projectId, userId)
            .map(LearningRepository.ProfileRow::level)
            .orElse("INTERMEDIATE");
    return Optional.of(new ActivePath(pathId.get(), level, List.copyOf(topics)));
  }

  @Override
  public Map<String, String> conceptLabels() {
    Map<String, String> labels = new LinkedHashMap<>();
    catalogue.concepts().forEach(c -> labels.put(c.key(), c.label()));
    catalogue.foundational().forEach(c -> labels.put(c.key(), c.label()));
    return labels;
  }

  @Override
  public Map<UUID, String> titles(java.util.Collection<UUID> topicIds) {
    return repository.topicTitles(topicIds);
  }

  @Override
  public void resetProgress(UUID projectId, UUID userId) {
    repository.deleteProgress(projectId, userId);
  }

  @Override
  public Optional<TopicContext> context(UUID topicId, UUID userId) {
    Optional<UUID> pathId = repository.pathOfTopic(topicId);
    if (pathId.isEmpty()) return Optional.empty();
    var path = repository.pathRow(pathId.get()).orElseThrow();
    List<LearningRepository.TopicRow> topics = repository.topics(path.id(), userId);
    Map<UUID, LearningRepository.TopicRow> byId = new LinkedHashMap<>();
    topics.forEach(t -> byId.put(t.id(), t));
    var t = byId.get(topicId);
    Map<String, String> labels = new LinkedHashMap<>();
    catalogue.concepts().forEach(c -> labels.put(c.key(), c.label()));
    catalogue.foundational().forEach(c -> labels.put(c.key(), c.label()));
    List<String> conceptKeys = repository.topicConcepts(topicId);
    List<String> concepts = new ArrayList<>();
    for (String key : conceptKeys) concepts.add(labels.getOrDefault(key, key));
    List<Anchor> anchors =
        repository.anchors(topicId).stream()
            .map(a ->
                new Anchor(a.fileId(), a.path(), a.startLine(), a.endLine(), a.symbol(), a.valid()))
            .toList();
    String level =
        repository
            .profile(path.projectId(), userId)
            .map(LearningRepository.ProfileRow::level)
            .orElse("INTERMEDIATE");
    return Optional.of(
        new TopicContext(
            topicId,
            path.projectId(),
            path.id(),
            path.status().equals("ACTIVE"),
            t.title(),
            t.description(),
            t.difficulty(),
            t.estMinutes(),
            t.objectives(),
            concepts,
            List.copyOf(conceptKeys),
            t.prerequisites().stream()
                .map(byId::get)
                .filter(java.util.Objects::nonNull)
                .map(LearningRepository.TopicRow::title)
                .toList(),
            anchors,
            t.generalConcept(),
            level,
            t.status()));
  }

  @Override
  public Progress advance(UUID topicId, UUID userId, String status) {
    UUID pathId = repository.pathOfTopic(topicId).orElseThrow();
    String current =
        repository.topics(pathId, userId).stream()
            .filter(x -> x.id().equals(topicId))
            .map(LearningRepository.TopicRow::status)
            .findFirst()
            .orElse("NOT_STARTED");
    if (RANK.getOrDefault(status, 0) <= RANK.getOrDefault(current, 0)) {
      return new Progress(topicId, current, "AUTO");
    }
    var p = progress.set(topicId, userId, status, "AUTO");
    return new Progress(p.topicId(), p.status(), p.source());
  }

  @Override
  public Optional<UUID> next(UUID topicId, UUID userId) {
    UUID pathId = repository.pathOfTopic(topicId).orElseThrow();
    List<LearningRepository.TopicRow> topics = repository.topics(pathId, userId);
    boolean after = false;
    for (var t : topics) {
      if (after && !t.status().equals("COMPLETED") && !t.status().equals("SKIPPED"))
        return Optional.of(t.id());
      if (t.id().equals(topicId)) after = true;
    }
    return Optional.empty();
  }

  @Override
  public List<TopicItem> activePathTopics(UUID projectId, UUID userId) {
    Optional<UUID> pathId = repository.activePathId(projectId, userId);
    if (pathId.isEmpty()) return List.of();
    Map<UUID, String> moduleTitles = new LinkedHashMap<>();
    repository.modules(pathId.get()).forEach(m -> moduleTitles.put(m.id(), m.title()));
    return repository.topics(pathId.get(), userId).stream()
        .map(t ->
            new TopicItem(
                t.id(), t.title(), moduleTitles.getOrDefault(t.moduleId(), ""), t.status()))
        .toList();
  }
}
