package com.codementor.analysis;

import java.util.UUID;

/** Published when the ANALYZING stage finished (consumed by indexing). */
public record ProjectAnalyzed(UUID projectId, UUID jobId, String analysisVersion) {}
