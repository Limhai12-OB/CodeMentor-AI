package com.codementor.indexing.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.codementor.ai.AiGateway;
import com.codementor.ai.EmbeddingModelInfo;
import com.codementor.indexing.internal.IndexRepository.PendingChunk;
import com.codementor.indexing.internal.IndexRepository.Version;
import com.codementor.jobs.JobContext;
import com.codementor.jobs.JobType;
import com.codementor.shared.ApiException;
import com.codementor.shared.ErrorCode;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Embedding pipeline behaviour (RP §8, MODEL_ROUTING.md §7.6, §8; P4-18). */
class EmbeddingJobTest {

  final UUID project = UUID.randomUUID();
  final UUID version = UUID.randomUUID();
  final AiGateway ai = mock(AiGateway.class);
  final IndexRepository repository = mock(IndexRepository.class);
  final List<PendingChunk> store = new ArrayList<>();
  final List<Integer> requestedBatches = new ArrayList<>();
  final List<String> messages = new ArrayList<>();
  int embedded;

  @BeforeEach
  void setUp() {
    for (int i = 0; i < 40; i++)
      store.add(new PendingChunk(UUID.randomUUID(), "sha" + i, "h", "content " + i));
    when(ai.embeddingModel()).thenReturn(new EmbeddingModelInfo("bge-m3:latest", "digest", 4));
    when(repository.version(version))
        .thenAnswer(inv ->
            java.util.Optional.of(
                new Version(
                    version,
                    project,
                    "BUILDING",
                    "bge-m3:latest",
                    "digest",
                    4,
                    40,
                    embedded,
                    null)));
    when(repository.pending(eq(version), anyInt()))
        .thenAnswer(inv -> {
          int n = inv.getArgument(1);
          requestedBatches.add(n);
          return store.subList(embedded, Math.min(store.size(), embedded + n));
        });
    when(repository.cached(anyList(), anyString(), any(), anyInt())).thenReturn(new HashMap<>());
    org.mockito.Mockito.doAnswer(
            inv -> {
              embedded += ((List<?>) inv.getArgument(5)).size();
              return null;
            })
        .when(repository)
        .storeEmbeddings(any(), any(), any(), any(), anyInt(), anyList(), anyList(), any());
    when(repository.activate(version)).thenReturn(true);
  }

  EmbeddingJob job(Duration retry) {
    return new EmbeddingJob(
        ai,
        repository,
        mock(IndexBuilder.class),
        mock(VectorIndexes.class),
        new IndexingProperties(32, retry, 20_000, 0.4, 1.0, 1.0, 1.5));
  }

  JobContext ctx() {
    JobContext ctx = mock(JobContext.class);
    when(ctx.projectId()).thenReturn(project);
    when(ctx.type()).thenReturn(JobType.REINDEX);
    when(ctx.params()).thenReturn(Map.of(IndexingStage.VERSION_KEY, version.toString()));
    when(ctx.resumeState()).thenReturn(Map.of());
    org.mockito.Mockito.doAnswer(inv -> messages.add(inv.getArgument(0)))
        .when(ctx)
        .message(anyString());
    return ctx;
  }

  static List<float[]> vectors(int n, int dim) {
    List<float[]> out = new ArrayList<>();
    for (int i = 0; i < n; i++) out.add(new float[dim]);
    return out;
  }

  @Test
  void embedsInBatchesAndSwapsTheVersionIn() throws Exception {
    when(ai.embed(anyList())).thenAnswer(inv -> vectors(((List<?>) inv.getArgument(0)).size(), 4));
    job(Duration.ZERO).run(ctx());
    assertThat(requestedBatches).startsWith(32, 32, 32);
    assertThat(embedded).isEqualTo(40);
    verify(repository).activate(version);
    verify(repository).deleteObsolete(project);
  }

  @Test
  void aTimeoutHalvesTheBatchDownToEight() throws Exception {
    when(ai.embed(anyList()))
        .thenAnswer(inv -> {
          int n = ((List<?>) inv.getArgument(0)).size();
          if (n > 8) throw new ApiException(ErrorCode.GENERATION_TIMEOUT, "slow");
          return vectors(n, 4);
        });
    job(Duration.ZERO).run(ctx());
    assertThat(requestedBatches).startsWith(32, 16, 8, 8);
    assertThat(embedded).isEqualTo(40);
  }

  @Test
  void backgroundWorkWaitsWhileAnInteractiveAnswerIsGenerated() throws Exception {
    AtomicInteger checks = new AtomicInteger();
    when(ai.interactiveGenerationActive()).thenAnswer(inv -> checks.incrementAndGet() <= 2);
    when(ai.embed(anyList())).thenAnswer(inv -> vectors(((List<?>) inv.getArgument(0)).size(), 4));
    job(Duration.ZERO).run(ctx());
    assertThat(messages).contains("Paused while an AI answer is generated…");
    assertThat(embedded).isEqualTo(40);
  }

  @Test
  void ollamaStayingDownFailsWithAiUnavailableAndKeepsTheBuild() {
    when(ai.embeddingModel()).thenThrow(new ApiException(ErrorCode.AI_UNAVAILABLE, "down"));
    assertThatThrownBy(() -> job(Duration.ZERO).run(ctx()))
        .isInstanceOf(ApiException.class)
        .satisfies(e -> assertThat(((ApiException) e).code()).isEqualTo(ErrorCode.AI_UNAVAILABLE));
    verify(repository, never()).activate(any());
    verify(repository, never())
        .fail(any(), any()); // chunks stay searchable; resume embeds the rest
  }

  @Test
  void aWrongDimensionIsRejected() {
    when(ai.embed(anyList())).thenAnswer(inv -> vectors(((List<?>) inv.getArgument(0)).size(), 3));
    assertThatThrownBy(() -> job(Duration.ZERO).run(ctx()))
        .isInstanceOf(ApiException.class)
        .hasMessageContaining("3 dimensions instead of 4");
    verify(repository, never()).activate(any());
  }

  @Test
  void cachedVectorsAreNotRecomputed() throws Exception {
    Map<String, float[]> all = new HashMap<>();
    for (PendingChunk c : store) all.put(c.sha256(), new float[4]);
    when(repository.cached(anyList(), anyString(), any(), anyInt())).thenReturn(all);
    job(Duration.ZERO).run(ctx());
    verify(ai, never()).embed(anyList());
    assertThat(embedded).isEqualTo(40);
  }
}
