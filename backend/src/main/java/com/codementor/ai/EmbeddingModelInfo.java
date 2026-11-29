package com.codementor.ai;

import org.jspecify.annotations.Nullable;

/** The embedding model in use: name, Ollama digest (detects re-pulls) and the probed dimension. */
public record EmbeddingModelInfo(String model, @Nullable String digest, int dimension) {}
