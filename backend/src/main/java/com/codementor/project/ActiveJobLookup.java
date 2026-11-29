package com.codementor.project;

import java.util.Optional;
import java.util.UUID;

/**
 * Supplies a project's active job for summaries. Implemented by the module that runs project jobs
 * ({@code ingestion}), so {@code project} doesn't depend on {@code jobs}.
 */
public interface ActiveJobLookup {

  Optional<ActiveJob> activeJob(UUID projectId);
}
