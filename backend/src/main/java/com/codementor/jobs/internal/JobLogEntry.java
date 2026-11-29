package com.codementor.jobs.internal;

import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** One entry of a job's log (stage transitions, warnings, outcome). */
record JobLogEntry(
    UUID id, String level, @Nullable String stage, String message, Instant createdAt) {}
