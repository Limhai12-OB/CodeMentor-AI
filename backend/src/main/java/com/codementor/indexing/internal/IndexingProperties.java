package com.codementor.indexing.internal;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Indexing settings (REPOSITORY_PROCESSING.md §8, INDEXING_STRATEGY.md §4.3).
 *
 * @param embedBatchSize first batch size; halves on timeout down to 8
 * @param aiRetryMaxWait how long embedding waits for Ollama to come back (exponential backoff)
 * @param exactSearchMaxChunks up to this many embedded chunks, vector search is exact (100% recall)
 * @param semanticMinSimilarity semantic candidates below this cosine similarity are dropped, so an
 *     unrelated query returns nothing instead of the nearest noise [Estimate for bge-m3; tuned with
 *     the retrieval suite, P4-21]
 * @param weightKeyword RRF weight of keyword candidates (RAG_SPECIFICATION §5.2)
 * @param weightSemantic RRF weight of semantic candidates
 * @param weightSymbol RRF weight of exact symbol hits
 */
@ConfigurationProperties("codementor.indexing")
record IndexingProperties(
    @DefaultValue("32") int embedBatchSize,
    @DefaultValue("5m") Duration aiRetryMaxWait,
    @DefaultValue("20000") int exactSearchMaxChunks,
    @DefaultValue("0.40") double semanticMinSimilarity,
    @DefaultValue("1.0") double weightKeyword,
    @DefaultValue("1.0") double weightSemantic,
    @DefaultValue("1.5") double weightSymbol) {}
