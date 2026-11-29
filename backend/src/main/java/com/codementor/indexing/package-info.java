/**
 * Search index (REPOSITORY_PROCESSING.md §7–8, RAG_SPECIFICATION.md §3, INDEXING_STRATEGY.md):
 * chunking, full-text fields, embeddings, index versions with atomic swap, and retrieval queries
 * (keyword, vector, hybrid). Sensitive files are never chunked; secret values are masked before any
 * text is stored or embedded.
 */
@ApplicationModule(
    displayName = "Indexing",
    allowedDependencies = {"shared", "project", "analysis", "ai", "security", "workspace", "jobs"})
package com.codementor.indexing;

import org.springframework.modulith.ApplicationModule;
