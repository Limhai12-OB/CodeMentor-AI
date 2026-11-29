package com.codementor.shared;

import java.util.Locale;
import org.springframework.http.HttpStatus;

/**
 * Stable, machine-readable error codes returned in Problem Details ({@code code} property). The
 * catalogue is defined in docs/api/API_CONTRACTS.md §11.3. Never rename a code; add new ones.
 */
public enum ErrorCode {
  // 400
  VALIDATION_FAILED(HttpStatus.BAD_REQUEST, "Validation failed"),
  PATH_INVALID(HttpStatus.BAD_REQUEST, "Invalid path"),
  // 403
  CSRF_HEADER_MISSING(HttpStatus.FORBIDDEN, "Client header missing"),
  HOST_NOT_ALLOWED(HttpStatus.FORBIDDEN, "Host not allowed"),
  ORIGIN_NOT_ALLOWED(HttpStatus.FORBIDDEN, "Origin not allowed"),
  // 404
  RESOURCE_NOT_FOUND(HttpStatus.NOT_FOUND, "Resource not found"),
  PROJECT_NOT_FOUND(HttpStatus.NOT_FOUND, "Project not found"),
  FILE_NOT_FOUND(HttpStatus.NOT_FOUND, "File not found"),
  JOB_NOT_FOUND(HttpStatus.NOT_FOUND, "Job not found"),
  // 405 / 406 / 413 / 415
  METHOD_NOT_ALLOWED(HttpStatus.METHOD_NOT_ALLOWED, "Method not allowed"),
  NOT_ACCEPTABLE(HttpStatus.NOT_ACCEPTABLE, "Not acceptable"),
  PAYLOAD_TOO_LARGE(HttpStatus.CONTENT_TOO_LARGE, "Payload too large"),
  UNSUPPORTED_MEDIA_TYPE(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "Unsupported media type"),
  // 409
  CONFIRMATION_REQUIRED(HttpStatus.CONFLICT, "Confirmation required"),
  JOB_ALREADY_RUNNING(HttpStatus.CONFLICT, "Job already running"),
  JOB_NOT_RESUMABLE(HttpStatus.CONFLICT, "Job not resumable"),
  // 422
  IDEMPOTENCY_KEY_REUSED(HttpStatus.UNPROCESSABLE_CONTENT, "Idempotency key reused"),
  // 5xx
  AI_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "AI unavailable", true),
  STORAGE_FULL(HttpStatus.INSUFFICIENT_STORAGE, "Storage full"),
  INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "Internal error", true);

  private final HttpStatus status;
  private final String title;
  private final boolean retryable;

  ErrorCode(HttpStatus status, String title) {
    this(status, title, false);
  }

  ErrorCode(HttpStatus status, String title, boolean retryable) {
    this.status = status;
    this.title = title;
    this.retryable = retryable;
  }

  public HttpStatus status() {
    return status;
  }

  public String title() {
    return title;
  }

  public boolean retryable() {
    return retryable;
  }

  /** Problem type URI, e.g. {@code https://codementor.local/problems/job-not-found}. */
  public String typeUri() {
    return "https://codementor.local/problems/" + name().toLowerCase(Locale.ROOT).replace('_', '-');
  }

  /** Default code for an HTTP status raised by the framework (unknown route, bad method, ...). */
  public static ErrorCode forStatus(int status) {
    return switch (status) {
      case 400 -> VALIDATION_FAILED;
      case 403 -> HOST_NOT_ALLOWED;
      case 404 -> RESOURCE_NOT_FOUND;
      case 405 -> METHOD_NOT_ALLOWED;
      case 406 -> NOT_ACCEPTABLE;
      case 413 -> PAYLOAD_TOO_LARGE;
      case 415 -> UNSUPPORTED_MEDIA_TYPE;
      default -> status >= 500 ? INTERNAL_ERROR : VALIDATION_FAILED;
    };
  }
}
