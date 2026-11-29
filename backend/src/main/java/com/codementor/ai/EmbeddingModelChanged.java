package com.codementor.ai;

/**
 * Published when the embedding model assignment changes; the indexing module (Phase 4) marks index
 * versions built with the previous model as STALE (FR-039).
 */
public record EmbeddingModelChanged(String previousModel, String newModel, int newDimension) {}
