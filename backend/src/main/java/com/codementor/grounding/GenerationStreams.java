package com.codementor.grounding;

import com.codementor.ai.AiGateway;
import com.codementor.ai.GenerationRequest;
import com.codementor.ai.GenerationResult;
import com.codementor.ai.StreamListener;
import com.codementor.shared.ApiException;
import com.codementor.shared.Correlation;
import com.codementor.shared.ErrorCode;
import com.codementor.shared.ProblemResponses;
import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * Runs a streamed generation behind the SSE protocol of API_CONTRACTS.md §6.3: {@code queue} →
 * {@code meta} → {@code thinking}/{@code delta}… → {@code done} or {@code error}, with a heartbeat
 * comment every 15 s. Deltas pass through the citation filter, so only validated markers reach the
 * client (AI_ARCHITECTURE §11.2). A client disconnect cancels the generation (MR §7.8; AC-DD-06).
 */
@Component
public class GenerationStreams implements DisposableBean {

  private static final Logger log = LoggerFactory.getLogger(GenerationStreams.class);
  static final long EMITTER_TIMEOUT_MS = TimeUnit.MINUTES.toMillis(10);
  static final long HEARTBEAT_SECONDS = 15;

  /** What happened, handed to the caller to persist and build the {@code done} payload. */
  public record Finished(GenerationResult result, CitationValidator.Result validated) {}

  /** The caller's part: the {@code meta} payload and, at the end, the {@code done} payload. */
  public interface Handler {
    Map<String, Object> meta(@Nullable String generationId, String model, boolean fallbackUsed);

    Map<String, Object> done(Finished finished);
  }

  private final AiGateway ai;
  private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
  private final ScheduledExecutorService heartbeat =
      Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "sse-heartbeat");
        t.setDaemon(true);
        return t;
      });

  public GenerationStreams(AiGateway ai) {
    this.ai = ai;
  }

  /** Starts a generation; returns the emitter immediately. */
  public SseEmitter generate(
      GenerationRequest request, CitationValidator validator, Handler handler) {
    Stream s = new Stream();
    String correlationId = Correlation.current();
    executor.execute(() -> {
      if (correlationId != null) MDC.put(Correlation.MDC_KEY, correlationId);
      try {
        run(s, request, validator, handler);
      } finally {
        MDC.clear();
      }
    });
    return s.emitter;
  }

  /** Serves a finished answer (cache hit): {@code meta} then {@code done}, no generation. */
  public SseEmitter replay(Map<String, Object> meta, Map<String, Object> done) {
    Stream s = new Stream();
    executor.execute(() -> {
      s.send("meta", meta);
      s.send("done", done);
      s.complete();
    });
    return s.emitter;
  }

  private void run(
      Stream s, GenerationRequest request, CitationValidator validator, Handler handler) {
    CitationValidator.Stream filter = validator.stream();
    try {
      if (ai.interactiveGenerationActive()) {
        s.send("queue", Map.of("position", 1, "reason", "WAITING_FOR_MODEL"));
      }
      GenerationResult result =
          ai.stream(
              request,
              new StreamListener() {
                long lastThinking;

                @Override
                public void onStart(String generationId, String model, boolean fallbackUsed) {
                  s.generationId.set(generationId);
                  if (s.gone.get()) {
                    ai.cancel(generationId);
                    return;
                  }
                  s.send("meta", handler.meta(generationId, model, fallbackUsed));
                }

                @Override
                public void onLoading(String model) {
                  s.send("loading", Map.of("model", model));
                }

                @Override
                public void onThinking(String delta) {
                  long now = System.currentTimeMillis();
                  if (now - lastThinking >= 1000) {
                    lastThinking = now;
                    s.send("thinking", Map.of("active", true));
                  }
                }

                @Override
                public void onContent(String delta) {
                  String text = filter.accept(delta);
                  if (!text.isEmpty()) s.send("delta", Map.of("text", text));
                }
              });
      if (!result.stopped() && result.content().isBlank()) {
        // Measured at G6: an always-reasoning model (qwen3:4b) can spend the whole output budget on
        // reasoning and return nothing. Never present that as an answer.
        throw new ApiException(
            ErrorCode.INVALID_OUTPUT,
            result.truncated()
                ? result.model()
                    + " used its whole output budget on reasoning and produced no answer."
                : result.model() + " returned an empty answer.",
            "Choose a non-reasoning model for this task in AI settings, then try again.",
            Map.of("model", result.model()));
      }
      String tail = filter.finish();
      if (!tail.isEmpty()) s.send("delta", Map.of("text", tail));
      // Re-validate the complete answer before it is stored (§11.2).
      CitationValidator.Result validated = validator.validate(result.content());
      if (!validated.rejections().isEmpty()) {
        log.info(
            "Removed {} invalid citation(s) from {} output ({}): {}",
            validated.rejections().size(),
            result.model(),
            request.templateId(),
            validated.rejections().stream()
                .map(CitationValidator.Rejection::reason)
                .distinct()
                .toList());
      }
      s.send("done", handler.done(new Finished(result, validated)));
    } catch (ApiException e) {
      s.send("error", ProblemResponses.problem(e.code(), e.detail(), e.hint(), e.properties()));
    } catch (RuntimeException e) {
      log.error("Streamed generation failed", e);
      s.send(
          "error",
          ProblemResponses.problem(
              ErrorCode.INTERNAL_ERROR, "Something went wrong while generating.", null, Map.of()));
    } finally {
      s.complete();
    }
  }

  @Override
  public void destroy() {
    executor.shutdownNow();
    heartbeat.shutdownNow();
  }

  /** One SSE connection: serialised sends, heartbeat, disconnect → cancel. */
  private final class Stream {
    final SseEmitter emitter = new SseEmitter(EMITTER_TIMEOUT_MS);
    final AtomicBoolean gone = new AtomicBoolean();
    final AtomicReference<String> generationId = new AtomicReference<>();
    final ScheduledFuture<?> beat;

    Stream() {
      Runnable disconnected =
          () -> {
            if (gone.compareAndSet(false, true)) {
              String id = generationId.get();
              if (id != null) ai.cancel(id);
            }
          };
      emitter.onCompletion(() -> {});
      emitter.onTimeout(disconnected);
      emitter.onError(e -> disconnected.run());
      beat =
          heartbeat.scheduleAtFixedRate(
              () -> sendRaw(SseEmitter.event().comment("hb")),
              HEARTBEAT_SECONDS,
              HEARTBEAT_SECONDS,
              TimeUnit.SECONDS);
    }

    void send(String name, Object data) {
      sendRaw(SseEmitter.event().name(name).data(data, MediaType.APPLICATION_JSON));
    }

    synchronized void sendRaw(SseEmitter.SseEventBuilder event) {
      if (gone.get()) return;
      try {
        emitter.send(event);
      } catch (IOException | IllegalStateException e) {
        // The client went away: stop the model too (AC-DD-06).
        if (gone.compareAndSet(false, true)) {
          String id = generationId.get();
          if (id != null) ai.cancel(id);
        }
      }
    }

    synchronized void complete() {
      beat.cancel(false);
      if (gone.get()) return;
      gone.set(true);
      emitter.complete();
    }
  }
}
