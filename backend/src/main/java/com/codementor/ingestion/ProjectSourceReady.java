package com.codementor.ingestion;

import java.util.UUID;

/**
 * Published when a project's files are extracted and inventoried (consumed by analysis, Phase 4).
 */
public record ProjectSourceReady(UUID projectId, UUID jobId) {}
