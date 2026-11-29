package com.codementor.indexing.internal;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Managed DDL for per-dimension HNSW indexes (INDEXING_STRATEGY.md §4.2, DATABASE_DESIGN §12.7).
 * pgvector indexes need a fixed dimension, so each dimension reported by a model probe gets an
 * expression + partial index. The statement is a fixed template; the dimension is a validated
 * integer from the probe (1–4096), never user input.
 */
@Component
class VectorIndexes {

  private static final Logger log = LoggerFactory.getLogger(VectorIndexes.class);

  private final JdbcClient jdbc;

  VectorIndexes(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  synchronized void ensure(int dim) {
    if (dim < 1 || dim > 4096)
      throw new IllegalArgumentException("Embedding dimension out of range: " + dim);
    boolean known =
        jdbc.sql("SELECT count(*) FROM vector_index_registry WHERE dim = :d")
                .param("d", dim)
                .query(Long.class)
                .single()
            > 0;
    if (known) return;
    String name = "ix_ce_hnsw_" + dim;
    log.info("Creating HNSW index {} for embedding dimension {}", name, dim);
    jdbc.sql(
            "CREATE INDEX IF NOT EXISTS "
                + name
                + " ON chunk_embedding USING hnsw ((embedding::vector("
                + dim
                + ")) vector_cosine_ops) WITH (m = 16, ef_construction = 64) WHERE dim = "
                + dim)
        .update();
    jdbc.sql(
            "INSERT INTO vector_index_registry (dim, index_name) VALUES (:d, :n) ON CONFLICT (dim) DO NOTHING")
        .param("d", dim)
        .param("n", name)
        .update();
  }
}
