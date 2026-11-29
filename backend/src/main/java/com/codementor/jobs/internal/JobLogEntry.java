package com.codementor.jobs.internal;

import java.time.Instant;
import java.util.UUID;

/** One entry of a job's log (stage transitions, warnings, outcome). */
record JobLogEntry(UUID id, String level, String stage, String message, Instant createdAt) {}
