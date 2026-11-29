package com.codementor.observability.internal;

import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** A recorded unexpected error (metadata only). */
record ErrorEventView(
    UUID id,
    String code,
    @Nullable String correlationId,
    @Nullable String source,
    @Nullable String exceptionClass,
    Instant createdAt) {}
