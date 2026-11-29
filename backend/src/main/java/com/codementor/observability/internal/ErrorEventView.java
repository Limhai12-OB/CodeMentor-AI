package com.codementor.observability.internal;

import java.time.Instant;
import java.util.UUID;

/** A recorded unexpected error (metadata only). */
record ErrorEventView(
    UUID id,
    String code,
    String correlationId,
    String source,
    String exceptionClass,
    Instant createdAt) {}
