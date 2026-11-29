package com.codementor.ai.internal;

/** Failure talking to Ollama, classified so callers can map it to user-facing error codes. */
final class OllamaCallException extends RuntimeException {

  enum Kind {
    /** Connection refused / unknown host / reset before a response. */
    UNREACHABLE,
    /** Non-2xx HTTP status. */
    HTTP_ERROR,
    /** First byte, idle or total timeout. */
    TIMEOUT,
    /** Response not understood (bad JSON, stream ended without {@code done}). */
    PROTOCOL,
    /** Error object inside a stream (format not documented; parsed defensively). */
    STREAM_ERROR,
    /** Cancelled by the caller. */
    CANCELLED
  }

  private final Kind kind;
  private final int status;

  OllamaCallException(Kind kind, int status, String message, Throwable cause) {
    super(message, cause);
    this.kind = kind;
    this.status = status;
  }

  OllamaCallException(Kind kind, String message) {
    this(kind, 0, message, null);
  }

  Kind kind() {
    return kind;
  }

  /** HTTP status for {@link Kind#HTTP_ERROR}, else 0. */
  int status() {
    return status;
  }
}
