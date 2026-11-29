package com.codementor.shared;

/**
 * Published when a request or job fails with an unexpected error. Carries metadata only (no
 * messages that could contain user content). The observability module records these locally.
 *
 * @param code stable error code
 * @param correlationId correlation ID of the failed request/job (may be null)
 * @param source endpoint (e.g. {@code GET /api/v1/jobs/{id}}) or job type
 * @param exceptionClass fully qualified exception class name
 */
public record UnhandledErrorOccurred(
    String code, String correlationId, String source, String exceptionClass) {}
