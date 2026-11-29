package com.codementor.jobs.internal;

import com.codementor.jobs.JobCancelledException;
import com.codementor.jobs.JobContext;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * In-memory state of a running job and the {@link JobContext} given to its handler. Progress is
 * persisted at most every {@value #PERSIST_INTERVAL_MS} ms (stage changes immediately) and pushed
 * to SSE subscribers on every persisted change.
 */
final class RunningJob implements JobContext {

  static final long PERSIST_INTERVAL_MS = 300;

  private final UUID jobId;
  private final com.codementor.jobs.JobType type;
  private final UUID projectId;
  private final Map<String, Object> params;
  private final Map<String, Object> initialResumeState;
  private final JobRepository repository;
  private final JobBroadcaster broadcaster;
  private final Clock clock;

  private String stage;
  private Instant stageStartedAt;
  private Double progress;
  private final Map<String, Long> counters = new LinkedHashMap<>();
  private final Map<String, Long> stageTimings = new LinkedHashMap<>();
  private String message;
  private Map<String, Object> resumeState;
  private String resultType;
  private UUID resultId;
  private long lastPersistMillis;

  RunningJob(JobRow row, JobRepository repository, JobBroadcaster broadcaster, Clock clock) {
    this.jobId = row.id();
    this.type = row.type();
    this.projectId = row.projectId();
    this.params = Map.copyOf(row.params());
    this.initialResumeState = Map.copyOf(row.resumeState());
    this.resumeState = row.resumeState().isEmpty() ? null : new LinkedHashMap<>(row.resumeState());
    this.counters.putAll(row.counters());
    this.stageTimings.putAll(row.stageTimings());
    this.stage = row.stage();
    this.progress = row.progress();
    this.repository = repository;
    this.broadcaster = broadcaster;
    this.clock = clock;
    this.stageStartedAt = clock.instant();
  }

  @Override
  public com.codementor.jobs.JobType type() {
    return type;
  }

  @Override
  public UUID jobId() {
    return jobId;
  }

  @Override
  public UUID projectId() {
    return projectId;
  }

  @Override
  public Map<String, Object> params() {
    return params;
  }

  @Override
  public Map<String, Object> resumeState() {
    return initialResumeState;
  }

  @Override
  public synchronized void stage(String newStage) {
    closeStageTiming();
    this.stage = newStage;
    this.stageStartedAt = clock.instant();
    repository.appendEvent(jobId, "INFO", newStage, "Stage started: " + newStage);
    persist(true, "stage");
  }

  @Override
  public synchronized void progress(Double fraction) {
    if (fraction != null && (fraction < 0 || fraction > 1 || fraction.isNaN())) {
      throw new IllegalArgumentException("progress must be within [0, 1]: " + fraction);
    }
    this.progress = fraction;
    persist(false, "progress");
  }

  @Override
  public synchronized void counter(String name, long value) {
    counters.put(name, value);
    persist(false, "progress");
  }

  @Override
  public synchronized void message(String text) {
    this.message = text == null || text.length() <= 500 ? text : text.substring(0, 500);
    persist(false, "progress");
  }

  @Override
  public void warn(String text) {
    repository.appendEvent(jobId, "WARNING", stage, text);
    broadcaster.publishWarning(jobId, text);
  }

  @Override
  public synchronized void checkpoint(Map<String, Object> state) {
    this.resumeState = new LinkedHashMap<>(state);
    persist(true, null);
  }

  @Override
  public synchronized void result(String type, UUID id) {
    this.resultType = type;
    this.resultId = id;
  }

  @Override
  public void throwIfCancelled() {
    if (repository.isCancelRequested(jobId)) {
      throw new JobCancelledException();
    }
  }

  /** Writes final in-memory state before the terminal status is recorded. */
  synchronized void flush() {
    closeStageTiming();
    repository.saveProgress(this);
  }

  private void closeStageTiming() {
    if (stage != null && stageStartedAt != null) {
      long ms = clock.millis() - stageStartedAt.toEpochMilli();
      stageTimings.merge(stage, ms, Long::sum);
      stageStartedAt = clock.instant();
    }
  }

  private void persist(boolean force, String eventName) {
    long now = clock.millis();
    if (!force && now - lastPersistMillis < PERSIST_INTERVAL_MS) {
      return;
    }
    lastPersistMillis = now;
    repository.saveProgress(this);
    if (eventName != null) {
      broadcaster.publishSnapshot(jobId, eventName);
    }
  }

  // Accessors used by JobRepository#saveProgress.
  String stage() {
    return stage;
  }

  Double progress() {
    return progress;
  }

  Map<String, Long> counters() {
    return Map.copyOf(counters);
  }

  Map<String, Long> stageTimings() {
    return Map.copyOf(stageTimings);
  }

  String message() {
    return message;
  }

  Map<String, Object> currentResumeState() {
    return resumeState;
  }

  String resultType() {
    return resultType;
  }

  UUID resultId() {
    return resultId;
  }
}
