package com.codementor.jobs.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.codementor.jobs.JobContext;
import com.codementor.jobs.JobHandler;
import com.codementor.jobs.JobRef;
import com.codementor.jobs.JobStatus;
import com.codementor.jobs.JobType;
import com.codementor.jobs.JobView;
import com.codementor.jobs.Jobs;
import com.codementor.shared.ApiException;
import com.codementor.shared.ErrorCode;
import com.codementor.support.AbstractIntegrationTest;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.json.JsonMapper;

/** P1-13: persistent jobs, progress over SSE, cancellation, failures and restart recovery. */
@Import(JobsIT.TestHandlerConfig.class)
class JobsIT extends AbstractIntegrationTest {

  enum Mode {
    SUCCEED,
    FAIL_EXPECTED,
    FAIL_UNEXPECTED,
    BLOCK_UNTIL_CANCELLED
  }

  static final AtomicReference<Mode> MODE = new AtomicReference<>(Mode.SUCCEED);
  static volatile CountDownLatch started = new CountDownLatch(1);
  static volatile String worker;

  /**
   * Test-only handler on a type that has no production handler yet (REINDEX now has one; lesson
   * prefetch arrives in Phase 7).
   */
  @TestConfiguration
  static class TestHandlerConfig {
    @Bean
    JobHandler testPipelineHandler() {
      return new JobHandler() {
        @Override
        public JobType type() {
          return JobType.GENERATE_LESSON_PREFETCH;
        }

        @Override
        public void run(JobContext ctx) throws Exception {
          worker = Thread.currentThread().getName();
          ctx.stage("EXTRACTING");
          ctx.counter("filesTotal", 10);
          started.countDown();
          switch (MODE.get()) {
            case SUCCEED -> {
              for (int i = 1; i <= 10; i++) {
                ctx.throwIfCancelled();
                ctx.counter("filesDone", i);
                ctx.progress(i / 10.0);
              }
              ctx.warn("2 files skipped: binary");
              ctx.stage("SCANNING");
              ctx.result("PROJECT", UUID.fromString("00000000-0000-7000-8000-0000000000aa"));
            }
            case FAIL_EXPECTED ->
                throw new ApiException(ErrorCode.STORAGE_FULL, "The disk is full.");
            case FAIL_UNEXPECTED -> throw new IllegalStateException("boom: internal detail");
            case BLOCK_UNTIL_CANCELLED -> {
              Instant deadline = Instant.now().plusSeconds(20);
              while (Instant.now().isBefore(deadline)) {
                ctx.throwIfCancelled();
                Thread.sleep(50);
              }
            }
          }
        }
      };
    }
  }

  @Autowired Jobs jobs;
  @Autowired JobRecovery recovery;
  @Autowired JdbcClient jdbc;
  @Autowired JsonMapper json;

  @BeforeEach
  void reset() {
    MODE.set(Mode.SUCCEED);
    started = new CountDownLatch(1);
  }

  @Test
  void successfulJobRecordsStagesCountersTimingsAndResult() throws Exception {
    JobRef ref = jobs.submit(JobType.GENERATE_LESSON_PREFETCH, null, Map.of("source", "test"));
    assertThat(ref.status()).isEqualTo(JobStatus.QUEUED);

    JobView done = awaitTerminal(ref.id());
    assertThat(done.status()).isEqualTo(JobStatus.SUCCEEDED);
    assertThat(done.stage()).isEqualTo("SCANNING");
    assertThat(done.progress()).isEqualTo(1.0);
    assertThat(done.counters()).containsEntry("filesTotal", 10L).containsEntry("filesDone", 10L);
    assertThat(done.resultRef()).isNotNull();
    assertThat(done.resultRef().type()).isEqualTo("PROJECT");
    assertThat(done.error()).isNull();

    HttpResponse<String> log = get("/api/v1/jobs/" + ref.id() + "/log?limit=50");
    assertThat(log.statusCode()).isEqualTo(200);
    assertThat(log.body())
        .contains("Stage started: EXTRACTING", "2 files skipped: binary", "Finished: SUCCEEDED");
  }

  @Test
  void expectedFailureKeepsItsErrorCode() throws Exception {
    MODE.set(Mode.FAIL_EXPECTED);
    JobView failed =
        awaitTerminal(jobs.submit(JobType.GENERATE_LESSON_PREFETCH, null, Map.of()).id());
    assertThat(failed.status()).isEqualTo(JobStatus.FAILED);
    assertThat(failed.error()).containsEntry("code", "STORAGE_FULL");
  }

  @Test
  void unexpectedFailureIsInternalErrorWithoutInternalDetailsAndIsRecorded() throws Exception {
    MODE.set(Mode.FAIL_UNEXPECTED);
    long before = jdbc.sql("SELECT count(*) FROM error_event").query(Long.class).single();
    JobView failed =
        awaitTerminal(jobs.submit(JobType.GENERATE_LESSON_PREFETCH, null, Map.of()).id());
    assertThat(failed.error()).containsEntry("code", "INTERNAL_ERROR");
    assertThat(failed.error().get("detail")).doesNotContain("boom");
    assertThat(jdbc.sql("SELECT count(*) FROM error_event").query(Long.class).single())
        .isEqualTo(before + 1);
  }

  @Test
  void aiGenerationJobsRunOnTheirOwnExecutorNotBehindPipelineJobs() throws Exception {
    // BACKEND_ARCHITECTURE.md §6: a long REINDEX must not queue a path generation behind it.
    assertThat(JobManager.PIPELINE)
        .containsExactlyInAnyOrder(JobType.IMPORT_PIPELINE, JobType.REANALYZE, JobType.REINDEX);
    JobRef ref = jobs.submit(JobType.GENERATE_LESSON_PREFETCH, null, Map.of());
    assertThat(awaitTerminal(ref.id()).status()).isEqualTo(JobStatus.SUCCEEDED);
    assertThat(worker).startsWith("job-generation-");
  }

  @Test
  void cancellationStopsARunningJobViaTheApi() throws Exception {
    MODE.set(Mode.BLOCK_UNTIL_CANCELLED);
    JobRef ref = jobs.submit(JobType.GENERATE_LESSON_PREFETCH, null, Map.of());
    assertThat(started.await(10, TimeUnit.SECONDS)).isTrue();

    HttpResponse<String> cancel = post("/api/v1/jobs/" + ref.id() + "/cancel");
    assertThat(cancel.statusCode()).isEqualTo(202);
    assertThat(json.readValue(cancel.body(), Map.class).get("status"))
        .isIn("CANCELLING", "CANCELLED");

    assertThat(awaitTerminal(ref.id()).status()).isEqualTo(JobStatus.CANCELLED);
    // idempotent on terminal jobs
    assertThat(post("/api/v1/jobs/" + ref.id() + "/cancel").statusCode()).isEqualTo(202);
  }

  @Test
  void sseStreamDeliversProgressAndTerminalEvent() throws Exception {
    MODE.set(Mode.BLOCK_UNTIL_CANCELLED);
    JobRef ref = jobs.submit(JobType.GENERATE_LESSON_PREFETCH, null, Map.of());
    assertThat(started.await(10, TimeUnit.SECONDS)).isTrue();

    HttpRequest request =
        HttpRequest.newBuilder(url("/api/v1/jobs/" + ref.id() + "/events"))
            .header("Accept", "text/event-stream")
            .build();
    HttpResponse<InputStream> stream =
        http.send(request, HttpResponse.BodyHandlers.ofInputStream());
    assertThat(stream.statusCode()).isEqualTo(200);

    List<String> eventNames = new ArrayList<>();
    Thread canceller =
        Thread.ofVirtual()
            .start(() -> {
              try {
                Thread.sleep(300);
                jobs.cancel(ref.id());
              } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
              }
            });
    try (BufferedReader reader =
        new BufferedReader(new InputStreamReader(stream.body(), StandardCharsets.UTF_8))) {
      String line;
      while ((line = reader.readLine()) != null) {
        if (line.startsWith("event:")) {
          eventNames.add(line.substring("event:".length()).trim());
        }
        if (eventNames.contains("cancelled")) {
          break;
        }
      }
    }
    canceller.join();
    assertThat(eventNames.getFirst()).isEqualTo("progress");
    assertThat(eventNames).contains("cancelled");
  }

  @Test
  void sseOnFinishedJobSendsTerminalEventImmediately() throws Exception {
    JobRef ref = jobs.submit(JobType.GENERATE_LESSON_PREFETCH, null, Map.of());
    awaitTerminal(ref.id());
    HttpResponse<String> r = get("/api/v1/jobs/" + ref.id() + "/events");
    assertThat(r.body()).contains("event:completed");
  }

  @Test
  void startupRecoveryMarksInFlightJobsInterrupted() {
    UUID id = UUID.randomUUID();
    jdbc.sql(
            "INSERT INTO job (id, type, status, created_at, updated_at) VALUES (:id, 'GENERATE_LESSON_PREFETCH', 'RUNNING', now(), now())")
        .param("id", id)
        .update();
    recovery.recover();
    JobView view = jobs.find(id).orElseThrow();
    assertThat(view.status()).isEqualTo(JobStatus.INTERRUPTED);
    assertThat(view.resumable())
        .isFalse(); // no resumable handler registered for GENERATE_LESSON_PREFETCH
  }

  @Test
  void resumingANonResumableJobIsAConflict() throws Exception {
    JobRef ref = jobs.submit(JobType.GENERATE_LESSON_PREFETCH, null, Map.of());
    awaitTerminal(ref.id());
    HttpResponse<String> r = post("/api/v1/jobs/" + ref.id() + "/resume");
    assertThat(r.statusCode()).isEqualTo(409);
    assertThat(json.readValue(r.body(), Map.class).get("code")).isEqualTo("JOB_NOT_RESUMABLE");
  }

  @Test
  void submittingATypeWithoutHandlerFails() {
    assertThatThrownBy(() -> jobs.submit(JobType.GRADE_ATTEMPT, null, Map.of()))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void jobsListFiltersActiveJobs() throws Exception {
    MODE.set(Mode.BLOCK_UNTIL_CANCELLED);
    JobRef ref = jobs.submit(JobType.GENERATE_LESSON_PREFETCH, null, Map.of());
    assertThat(started.await(10, TimeUnit.SECONDS)).isTrue();
    assertThat(jobs.list(true, null)).extracting(JobView::id).contains(ref.id());
    jobs.cancel(ref.id());
    awaitTerminal(ref.id());
    assertThat(jobs.list(true, null)).extracting(JobView::id).doesNotContain(ref.id());
    HttpResponse<String> api = get("/api/v1/jobs?active=false");
    assertThat(api.statusCode()).isEqualTo(200);
    assertThat(api.body()).contains(ref.id().toString());
  }

  private JobView awaitTerminal(UUID id) throws InterruptedException {
    Instant deadline = Instant.now().plus(Duration.ofSeconds(20));
    while (Instant.now().isBefore(deadline)) {
      JobView view = jobs.find(id).orElseThrow();
      if (view.status().isTerminal()) {
        return view;
      }
      Thread.sleep(50);
    }
    throw new AssertionError("Job " + id + " did not finish in time");
  }
}
