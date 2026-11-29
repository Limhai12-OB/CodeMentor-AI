package com.codementor.jobs.internal;

import com.codementor.jobs.JobStatus;
import com.codementor.jobs.JobView;
import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * Streams job updates to SSE subscribers (API_CONTRACTS.md §2.9): {@code progress}, {@code stage},
 * {@code warning}, and a terminal {@code completed} / {@code failed} / {@code cancelled} event,
 * plus a heartbeat comment so idle connections stay open.
 */
@Component
class JobBroadcaster {

  private static final Logger log = LoggerFactory.getLogger(JobBroadcaster.class);
  private static final long EMITTER_TIMEOUT_MS = Duration.ofMinutes(30).toMillis();

  private final Map<UUID, List<SseEmitter>> subscribers = new ConcurrentHashMap<>();
  private volatile Function<UUID, JobView> snapshots = id -> null;

  /** Wired by {@link JobManager} to avoid a constructor cycle. */
  void setSnapshotSource(Function<UUID, JobView> source) {
    this.snapshots = source;
  }

  SseEmitter subscribe(JobView current) {
    SseEmitter emitter = new SseEmitter(EMITTER_TIMEOUT_MS);
    UUID id = current.id();
    if (current.status().isTerminal()) {
      send(emitter, terminalEvent(current.status()), current);
      emitter.complete();
      return emitter;
    }
    List<SseEmitter> list = subscribers.computeIfAbsent(id, k -> new CopyOnWriteArrayList<>());
    list.add(emitter);
    Runnable remove = () -> list.remove(emitter);
    emitter.onCompletion(remove);
    emitter.onTimeout(remove);
    emitter.onError(e -> remove.run());
    send(emitter, "progress", current);
    return emitter;
  }

  void publishSnapshot(UUID jobId, String eventName) {
    List<SseEmitter> list = subscribers.get(jobId);
    if (list == null || list.isEmpty()) {
      return;
    }
    JobView view = snapshots.apply(jobId);
    if (view == null) {
      return;
    }
    list.forEach(e -> send(e, eventName, view));
  }

  void publishWarning(UUID jobId, String message) {
    List<SseEmitter> list = subscribers.get(jobId);
    if (list != null) {
      list.forEach(e -> send(e, "warning", Map.of("message", message)));
    }
  }

  /** Sends the terminal event and closes all streams of the job. */
  void publishTerminal(JobView view) {
    List<SseEmitter> list = subscribers.remove(view.id());
    if (list == null) {
      return;
    }
    String name = terminalEvent(view.status());
    for (SseEmitter emitter : list) {
      send(emitter, name, view);
      emitter.complete();
    }
  }

  @Scheduled(fixedDelayString = "${codementor.jobs.heartbeat-seconds:15}000")
  void heartbeat() {
    subscribers.values().forEach(list -> list.forEach(this::sendHeartbeat));
  }

  int subscriberCount(UUID jobId) {
    List<SseEmitter> list = subscribers.get(jobId);
    return list == null ? 0 : list.size();
  }

  private void sendHeartbeat(SseEmitter emitter) {
    try {
      emitter.send(SseEmitter.event().comment("hb"));
    } catch (IOException | IllegalStateException e) {
      emitter.completeWithError(e);
    }
  }

  private void send(SseEmitter emitter, String name, Object data) {
    try {
      emitter.send(SseEmitter.event().name(name).data(data, MediaType.APPLICATION_JSON));
    } catch (IOException | IllegalStateException e) {
      log.debug("SSE client disconnected: {}", e.getMessage());
      emitter.completeWithError(e);
    }
  }

  static String terminalEvent(JobStatus status) {
    return switch (status) {
      case SUCCEEDED -> "completed";
      case CANCELLED -> "cancelled";
      case INTERRUPTED -> "interrupted";
      default -> "failed";
    };
  }
}
