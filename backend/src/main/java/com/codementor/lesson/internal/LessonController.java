package com.codementor.lesson.internal;

import com.codementor.ai.AiGateway;
import com.codementor.learning.LessonStates;
import com.codementor.learning.Topics;
import com.codementor.project.Projects;
import com.codementor.shared.ApiException;
import com.codementor.shared.ApiPaths;
import com.codementor.shared.ErrorCode;
import com.codementor.shared.LearningActivity;
import com.codementor.shared.LocalUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/** Lessons (API_CONTRACTS.md §7.2). */
@RestController
@Validated
@Tag(name = "Lessons")
@RequestMapping(ApiPaths.V1)
class LessonController {

  @Schema(name = "LessonRequest")
  record LessonRequest(
      @Nullable @Pattern(regexp = "BEGINNER|INTERMEDIATE|ADVANCED") String depth,
      @Nullable Boolean regenerate) {}

  @Schema(name = "KnowledgeCheck")
  record KnowledgeCheck(String question, String answer) {}

  @Schema(name = "LessonSections")
  record SectionsView(
      @Nullable String concept,
      @Nullable String whyItExists,
      @Nullable String implementation,
      @Nullable String walkthrough,
      @Nullable String analogy,
      @Nullable String commonMistakes,
      @Nullable String summary,
      List<KnowledgeCheck> knowledgeChecks) {}

  @Schema(name = "LessonReference")
  record ReferenceView(
      @Schema(allowableValues = {"CITATION", "EXCERPT", "ANCHOR"}) String kind,
      UUID fileId,
      String path,
      int startLine,
      int endLine) {}

  @Schema(name = "LessonCitation")
  record CitationView(String marker, UUID fileId, String path, int startLine, int endLine) {}

  @Schema(name = "LessonView")
  record LessonView(
      UUID id,
      UUID topicId,
      int version,
      @Schema(allowableValues = {"BEGINNER", "INTERMEDIATE", "ADVANCED"}) String depth,
      String markdown,
      SectionsView sections,
      List<CitationView> citations,
      List<ReferenceView> references,
      String model,
      int wordCount,
      boolean stale,
      Instant createdAt) {}

  @Schema(name = "LessonListItem")
  record LessonListItem(
      UUID topicId,
      String topicTitle,
      String moduleTitle,
      @Schema(allowableValues = {"NONE", "READY", "GENERATING", "FAILED"}) String lessonStatus,
      @Schema(allowableValues = {"NOT_STARTED", "IN_PROGRESS", "COMPLETED", "SKIPPED"})
          String topicStatus,
      @Nullable Integer version) {}

  @Schema(name = "LessonTopicProgress")
  record ProgressView(UUID topicId, String status) {}

  private final ApplicationEventPublisher events;
  private final LessonService service;
  private final LessonRepository repository;
  private final Topics topics;
  private final Projects projects;
  private final AiGateway ai;

  LessonController(
      LessonService service,
      LessonRepository repository,
      Topics topics,
      Projects projects,
      AiGateway ai,
      ApplicationEventPublisher events) {
    this.events = events;
    this.service = service;
    this.repository = repository;
    this.topics = topics;
    this.projects = projects;
    this.ai = ai;
  }

  @GetMapping("/topics/{topicId}/lesson")
  @Operation(
      operationId = "getLesson",
      summary = "The current lesson of a topic (404 LESSON_NOT_GENERATED)")
  LessonView get(@PathVariable UUID topicId) {
    service.requireTopic(topicId);
    var row =
        repository
            .ready(topicId)
            .orElseThrow(() ->
                new ApiException(
                    ErrorCode.LESSON_NOT_GENERATED,
                    "No lesson has been generated for this topic yet."));
    var s = row.sections();
    List<KnowledgeCheck> checks = new ArrayList<>();
    if (s != null)
      s.knowledgeChecks().forEach(c -> checks.add(new KnowledgeCheck(c.question(), c.answer())));
    var sections =
        s == null
            ? new SectionsView(null, null, null, null, null, null, null, List.of())
            : new SectionsView(
                s.concept(),
                s.whyItExists(),
                s.implementation(),
                s.walkthrough(),
                s.analogy(),
                s.commonMistakes(),
                s.summary(),
                checks);
    List<CitationView> citations = new ArrayList<>();
    List<ReferenceView> references = new ArrayList<>();
    for (var r : repository.references(row.id())) {
      references.add(new ReferenceView(r.kind(), r.fileId(), r.path(), r.startLine(), r.endLine()));
      if (!r.kind().equals("ANCHOR")) {
        citations.add(
            new CitationView(
                "{{cite:" + r.fileId() + ":" + r.startLine() + "-" + r.endLine() + "}}",
                r.fileId(),
                r.path(),
                r.startLine(),
                r.endLine()));
      }
    }
    return new LessonView(
        row.id(),
        topicId,
        row.version(),
        row.depth(),
        row.bodyMd() == null ? "" : row.bodyMd(),
        sections,
        citations,
        references,
        row.model() == null ? "" : row.model(),
        row.wordCount() == null ? 0 : row.wordCount(),
        stale(row),
        row.createdAt());
  }

  @PostMapping(path = "/topics/{topicId}/lesson", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
  @Operation(
      operationId = "generateLesson",
      summary =
          "Generate (or replay) the topic's lesson (SSE; the previous version stays until success)")
  SseEmitter generate(
      @PathVariable UUID topicId,
      @Valid @RequestBody(required = false) @Nullable LessonRequest request) {
    return service.generate(
        topicId,
        request == null ? null : request.depth(),
        request != null && Boolean.TRUE.equals(request.regenerate()));
  }

  @PostMapping("/topics/{topicId}/lesson/viewed")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  @Operation(
      operationId = "lessonViewed",
      summary = "The learner opened the lesson (topic → IN_PROGRESS if not started)")
  void viewed(@PathVariable UUID topicId) {
    var topic = requireActive(topicId);
    topics.advance(topicId, LocalUser.ID, "IN_PROGRESS");
    publish(LearningActivity.Type.LESSON_OPENED, topic);
  }

  @PostMapping("/topics/{topicId}/lesson/complete")
  @Operation(
      operationId = "lessonComplete",
      summary = "The learner finished the lesson (topic → COMPLETED)")
  ProgressView complete(@PathVariable UUID topicId) {
    var topic = requireActive(topicId);
    var p = topics.advance(topicId, LocalUser.ID, "COMPLETED");
    publish(LearningActivity.Type.LESSON_COMPLETED, topic);
    return new ProgressView(p.topicId(), p.status());
  }

  @GetMapping("/projects/{projectId}/lessons")
  @Operation(
      operationId = "listLessons",
      summary = "Lessons of the active path's topics, in path order")
  List<LessonListItem> list(@PathVariable UUID projectId) {
    if (!projects.exists(projectId))
      throw new ApiException(ErrorCode.PROJECT_NOT_FOUND, "Project not found.");
    List<LessonListItem> out = new ArrayList<>();
    for (Topics.TopicItem t : topics.activePathTopics(projectId, LocalUser.ID)) {
      var ready = repository.ready(t.topicId());
      String status =
          ready.isPresent()
              ? "READY"
              : repository
                  .latest(t.topicId())
                  .map(LessonRepository.Row::status)
                  .filter(s -> !s.equals("SUPERSEDED"))
                  .orElse("NONE");
      out.add(
          new LessonListItem(
              t.topicId(),
              t.title(),
              t.moduleTitle(),
              status,
              t.status(),
              ready.map(LessonRepository.Row::version).orElse(null)));
    }
    return out;
  }

  private Topics.TopicContext requireActive(UUID topicId) {
    Topics.TopicContext topic = service.requireTopic(topicId);
    if (!topic.pathActive()) {
      throw new ApiException(ErrorCode.PATH_ARCHIVED, "This path is archived and read-only.");
    }
    return topic;
  }

  /** History (FR-111): points at the current lesson, or at the topic if none is ready yet. */
  private void publish(LearningActivity.Type type, Topics.TopicContext topic) {
    var lesson = repository.ready(topic.topicId());
    events.publishEvent(
        new LearningActivity(
            type,
            topic.projectId(),
            LocalUser.ID,
            topic.topicId(),
            lesson.isPresent() ? "LESSON" : "TOPIC",
            lesson.map(LessonRepository.Row::id).orElse(topic.topicId()),
            lesson.isPresent() ? Map.of("version", lesson.get().version()) : Map.of()));
  }

  /** Made with an older prompt version, or a topic anchor no longer matches the code. */
  boolean stale(LessonRepository.Row row) {
    boolean olderPrompt =
        row.promptVersion() != null
            && row.promptVersion() != ai.promptVersion(LessonService.TEMPLATE);
    boolean anchorsMoved =
        topics
            .context(row.topicId(), LocalUser.ID)
            .map(c -> c.anchors().stream().anyMatch(a -> !a.valid()))
            .orElse(false);
    return olderPrompt || anchorsMoved;
  }

  /** LessonStates SPI for learning's topic views. */
  @Component
  static class States implements LessonStates {
    private final LessonRepository repository;
    private final AiGateway ai;

    States(LessonRepository repository, AiGateway ai) {
      this.repository = repository;
      this.ai = ai;
    }

    @Override
    public State of(UUID topicId) {
      return repository
          .ready(topicId)
          .map(r ->
              new State(
                  true,
                  r.version(),
                  r.promptVersion() != null
                      && r.promptVersion() != ai.promptVersion(LessonService.TEMPLATE)))
          .orElse(new State(false, null, false));
    }
  }
}
