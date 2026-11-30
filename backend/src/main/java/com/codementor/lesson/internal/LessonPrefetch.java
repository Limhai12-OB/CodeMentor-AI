package com.codementor.lesson.internal;

import com.codementor.ai.AiGateway;
import com.codementor.ai.GenerationResult;
import com.codementor.ai.StreamListener;
import com.codementor.ai.TaskType;
import com.codementor.grounding.CitationValidator;
import com.codementor.jobs.JobContext;
import com.codementor.jobs.JobHandler;
import com.codementor.jobs.JobType;
import com.codementor.jobs.Jobs;
import com.codementor.learning.Topics;
import com.codementor.shared.ApiException;
import com.codementor.shared.LocalUser;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Prefetch of the next lesson (LESSON_GENERATION.md §4.4; P7-05): after a lesson succeeds, the next
 * topic's lesson is generated as a background job when the setting is on. It runs at background
 * priority and cancels itself as soon as an interactive request is waiting, so it never delays the
 * learner.
 */
@Component
class LessonPrefetch implements JobHandler {

  private static final Logger log = LoggerFactory.getLogger(LessonPrefetch.class);

  private final Topics topics;
  private final LessonRepository repository;
  private final ObjectProvider<LessonService> lessons;
  private final ObjectProvider<Jobs> jobs;
  private final AiGateway ai;

  LessonPrefetch(
      Topics topics,
      LessonRepository repository,
      ObjectProvider<LessonService> lessons,
      ObjectProvider<Jobs> jobs,
      AiGateway ai) {
    this.topics = topics;
    this.repository = repository;
    this.lessons = lessons;
    this.jobs = jobs;
    this.ai = ai;
  }

  @EventListener
  void onLessonReady(LessonService.LessonReady ready) {
    if (!ai.prefetchNextLesson()) return;
    topics
        .next(ready.topicId(), LocalUser.ID)
        .ifPresent(next -> {
          var latest = repository.latest(next);
          if (latest.isPresent()
              && (latest.get().status().equals("READY")
                  || latest.get().status().equals("GENERATING"))) return;
          try {
            jobs.getObject()
                .submit(
                    JobType.GENERATE_LESSON_PREFETCH,
                    ready.projectId(),
                    Map.of("topicId", next.toString()));
          } catch (ApiException e) {
            log.info(
                "Lesson prefetch not started ({})",
                e.code()); // e.g. another job runs for the project
          }
        });
  }

  @Override
  public JobType type() {
    return JobType.GENERATE_LESSON_PREFETCH;
  }

  @Override
  public void run(JobContext ctx) throws Exception {
    UUID topicId = UUID.fromString(String.valueOf(ctx.params().get("topicId")));
    LessonService service = lessons.getObject();
    var topic = service.requireTopic(topicId);
    if (repository.ready(topicId).isPresent() || !topic.pathActive()) {
      ctx.message("Lesson already available");
      return;
    }
    if (ai.interactiveGenerationActive()) {
      ctx.message("Skipped: an interactive AI request is running");
      return;
    }
    ctx.stage("GENERATING");
    ctx.message("Preparing the lesson “" + topic.title() + "”");
    var c = service.context(topic);
    UUID lessonId =
        repository.startVersion(
            topicId,
            topic.learnerLevel(),
            ai.configuredModel(TaskType.LESSON_GENERATION),
            LessonService.TEMPLATE,
            ai.promptVersion(LessonService.TEMPLATE));
    AtomicReference<String> generationId = new AtomicReference<>();
    AtomicBoolean yielded = new AtomicBoolean();
    GenerationResult result;
    try {
      result =
          ai.stream(
              service.backgroundRequest(topic, c),
              new StreamListener() {
                @Override
                public void onStart(String id, String model, boolean fallbackUsed) {
                  generationId.set(id);
                }

                @Override
                public void onThinking(String delta) {
                  yieldIfNeeded();
                }

                @Override
                public void onContent(String delta) {
                  yieldIfNeeded();
                }

                private void yieldIfNeeded() {
                  if (!yielded.get()
                      && ai.interactiveGenerationActive()
                      && generationId.get() != null) {
                    yielded.set(true);
                    ai.cancel(generationId.get());
                  }
                }
              });
    } catch (ApiException e) {
      repository.markFailed(lessonId);
      throw e;
    }
    if (result.stopped() || yielded.get()) {
      repository.markFailed(lessonId);
      ctx.message("Stopped to make room for an interactive request");
      return;
    }
    try {
      CitationValidator validator =
          new CitationValidator(c.evidence(), service.files(topic.projectId()), true);
      var finished =
          service.finish(
              topic,
              c,
              validator,
              topic.learnerLevel(),
              result,
              validator.validate(result.content()));
      repository.markReady(
          lessonId,
          topicId,
          finished.model(),
          finished.markdown(),
          finished.sections(),
          finished.words(),
          finished.references());
      ctx.message("Lesson ready");
    } catch (ApiException e) {
      repository.markFailed(lessonId);
      throw e;
    }
  }
}
