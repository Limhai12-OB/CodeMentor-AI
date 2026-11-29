package com.codementor.indexing.internal;

import com.codementor.ai.AiGateway;
import com.codementor.ai.EmbeddingModelInfo;
import com.codementor.indexing.internal.IndexRepository.PendingChunk;
import com.codementor.indexing.internal.IndexRepository.Version;
import com.codementor.jobs.JobContext;
import com.codementor.jobs.JobHandler;
import com.codementor.jobs.JobType;
import com.codementor.shared.ApiException;
import com.codementor.shared.ErrorCode;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * {@code REINDEX}: computes embeddings for an index version and swaps it in when complete
 * (REPOSITORY_PROCESSING.md §8, MODEL_ROUTING.md §7.6, §8). Started automatically after an import
 * (param {@code indexVersionId}), or by the user ({@code POST /analysis} with scope INDEX_ONLY:
 * re-chunk into a new version, then embed).
 *
 * <ul>
 *   <li>Batches of 32 chunks, one request in flight; a timeout halves the batch (32 → 16 → 8).
 *   <li>Embedding cache by (content hash, model), ignoring entries from another model digest.
 *   <li>Resumable: chunks without a vector are the pending work. Cancel stops at the next batch.
 *   <li>Yields while an interactive generation runs or waits.
 *   <li>Ollama down: retries with exponential backoff up to {@code aiRetryMaxWait}, then fails with
 *       {@code AI_UNAVAILABLE}; keyword search keeps working on the built chunks.
 * </ul>
 */
@Component
class EmbeddingJob implements JobHandler {

  private static final Logger log = LoggerFactory.getLogger(EmbeddingJob.class);
  static final int MIN_BATCH = 8;

  private final AiGateway ai;
  private final IndexRepository repository;
  private final IndexBuilder builder;
  private final VectorIndexes vectorIndexes;
  private final IndexingProperties properties;

  EmbeddingJob(
      AiGateway ai,
      IndexRepository repository,
      IndexBuilder builder,
      VectorIndexes vectorIndexes,
      IndexingProperties properties) {
    this.ai = ai;
    this.repository = repository;
    this.builder = builder;
    this.vectorIndexes = vectorIndexes;
    this.properties = properties;
  }

  @Override
  public JobType type() {
    return JobType.REINDEX;
  }

  @Override
  public boolean resumable() {
    return true;
  }

  @Override
  public void run(JobContext ctx) throws Exception {
    UUID versionId = versionToEmbed(ctx);
    ctx.stage("EMBEDDING");
    ctx.message("Computing embeddings for semantic search…");
    EmbeddingModelInfo model = withAiRetry(ctx, ai::embeddingModel);
    Version version = repository.version(versionId).orElseThrow(() -> gone(versionId));
    if (!version.status().equals("BUILDING")) {
      ctx.result("PROJECT", ctx.projectId());
      return; // already swapped in (resumed after completion) or abandoned
    }
    if (version.model() != null
        && (!version.model().equals(model.model()) || version.dim() != model.dimension())) {
      log.info("Embedding model changed during build of {}: re-embedding", versionId);
      repository.resetEmbeddings(versionId);
    }
    repository.setModel(versionId, model.model(), model.digest(), model.dimension());
    vectorIndexes.ensure(model.dimension());

    int batch = Math.max(MIN_BATCH, properties.embedBatchSize());
    long started = System.nanoTime();
    int embeddedThisRun = 0;
    while (true) {
      ctx.throwIfCancelled();
      yieldToInteractive(ctx);
      List<PendingChunk> pending = repository.pending(versionId, batch);
      if (pending.isEmpty()) break;
      Map<String, float[]> cached =
          repository.cached(
              pending.stream().map(PendingChunk::sha256).distinct().toList(),
              model.model(),
              model.digest(),
              model.dimension());
      List<PendingChunk> misses =
          pending.stream().filter(c -> !cached.containsKey(c.sha256())).toList();
      Map<String, float[]> fresh = new LinkedHashMap<>();
      if (!misses.isEmpty()) {
        List<float[]> vectors;
        try {
          final List<String> inputs =
              misses.stream().map(c -> c.header() + "\n" + c.content()).toList();
          vectors = withAiRetry(ctx, () -> ai.embed(inputs));
        } catch (ApiException e) {
          if (e.code() == ErrorCode.GENERATION_TIMEOUT && batch > MIN_BATCH) {
            batch = Math.max(MIN_BATCH, batch / 2);
            ctx.warn("Embedding timed out; batch size reduced to " + batch);
            continue;
          }
          throw e;
        }
        if (vectors.size() != misses.size()) {
          throw new ApiException(
              ErrorCode.AI_ERROR,
              "The embedding model returned "
                  + vectors.size()
                  + " vectors for "
                  + misses.size()
                  + " inputs.",
              "Check the embedding model in AI settings.");
        }
        for (int i = 0; i < misses.size(); i++) {
          if (vectors.get(i).length != model.dimension()) {
            throw new ApiException(
                ErrorCode.AI_ERROR,
                "The embedding model returned "
                    + vectors.get(i).length
                    + " dimensions instead of "
                    + model.dimension()
                    + ".",
                "Re-run the model check in AI settings.");
          }
          fresh.put(misses.get(i).sha256(), vectors.get(i));
        }
      }
      List<float[]> ordered = new ArrayList<>(pending.size());
      for (PendingChunk c : pending) {
        ordered.add(
            cached.containsKey(c.sha256()) ? cached.get(c.sha256()) : fresh.get(c.sha256()));
      }
      repository.storeEmbeddings(
          ctx.projectId(),
          versionId,
          model.model(),
          model.digest(),
          model.dimension(),
          pending,
          ordered,
          fresh);
      embeddedThisRun += pending.size();
      Version now = repository.version(versionId).orElseThrow(() -> gone(versionId));
      ctx.counter("chunksTotal", now.chunkCount());
      ctx.counter("chunksEmbedded", now.embeddedCount());
      ctx.counter("cacheHits", cached.size());
      double seconds = Math.max(0.001, (System.nanoTime() - started) / 1e9);
      ctx.counter("chunksPerMinute", Math.round(embeddedThisRun / seconds * 60));
      ctx.progress(now.chunkCount() == 0 ? 1.0 : (double) now.embeddedCount() / now.chunkCount());
    }
    if (repository.activate(versionId)) {
      repository.deleteObsolete(ctx.projectId());
    }
    ctx.progress(1.0);
    ctx.message("Semantic search ready");
    ctx.result("PROJECT", ctx.projectId());
  }

  private UUID versionToEmbed(JobContext ctx) {
    Object fromResume = ctx.resumeState().get(IndexingStage.VERSION_KEY);
    Object fromParams = ctx.params().get(IndexingStage.VERSION_KEY);
    Object id = fromResume != null ? fromResume : fromParams;
    if (id != null) return UUID.fromString(id.toString());
    ctx.stage("INDEXING");
    ctx.message("Rebuilding the search index…");
    UUID versionId = builder.build(ctx);
    ctx.checkpoint(Map.of(IndexingStage.VERSION_KEY, versionId.toString()));
    return versionId;
  }

  /** Background work waits while the user is waiting for an answer (MODEL_ROUTING.md §8). */
  private void yieldToInteractive(JobContext ctx) throws InterruptedException {
    boolean announced = false;
    while (ai.interactiveGenerationActive()) {
      if (!announced) {
        ctx.message("Paused while an AI answer is generated…");
        announced = true;
      }
      ctx.throwIfCancelled();
      Thread.sleep(250);
    }
    if (announced) ctx.message("Computing embeddings for semantic search…");
  }

  /** Retries while Ollama is unreachable or busy, with exponential backoff up to the max wait. */
  private <T> T withAiRetry(JobContext ctx, Supplier<T> call) throws InterruptedException {
    long deadline = System.nanoTime() + properties.aiRetryMaxWait().toNanos();
    Duration wait = Duration.ofSeconds(2);
    while (true) {
      try {
        return call.get();
      } catch (ApiException e) {
        boolean transientError =
            e.code() == ErrorCode.AI_UNAVAILABLE || e.code() == ErrorCode.AI_BUSY;
        if (!transientError || System.nanoTime() + wait.toNanos() > deadline) throw e;
        ctx.message("Waiting for Ollama… (" + e.code() + ")");
        long until = System.nanoTime() + wait.toNanos();
        while (System.nanoTime() < until) {
          ctx.throwIfCancelled();
          Thread.sleep(200);
        }
        wait =
            wait.multipliedBy(2).compareTo(Duration.ofMinutes(1)) > 0
                ? Duration.ofMinutes(1)
                : wait.multipliedBy(2);
      }
    }
  }

  private static ApiException gone(UUID versionId) {
    return new ApiException(
        ErrorCode.PROJECT_NOT_FOUND, "The index being built no longer exists.", null);
  }
}
