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
  SYMBOL_NOT_FOUND(HttpStatus.NOT_FOUND, "Symbol not found"),
  PATH_NOT_FOUND(HttpStatus.NOT_FOUND, "Learning path not found"),
  MODULE_NOT_FOUND(HttpStatus.NOT_FOUND, "Module not found"),
  TOPIC_NOT_FOUND(HttpStatus.NOT_FOUND, "Topic not found"),
  DEFINITION_NOT_FOUND(HttpStatus.NOT_FOUND, "Definition not found"),
  GENERATION_NOT_FOUND(HttpStatus.NOT_FOUND, "Generation not found"),
  NARRATIVE_NOT_GENERATED(HttpStatus.NOT_FOUND, "Narrative not generated yet"),
  LESSON_NOT_GENERATED(HttpStatus.NOT_FOUND, "Lesson not generated yet"),
  QUIZ_NOT_FOUND(HttpStatus.NOT_FOUND, "Quiz not found"),
  QUESTION_NOT_FOUND(HttpStatus.NOT_FOUND, "Question not found"),
  ATTEMPT_NOT_FOUND(HttpStatus.NOT_FOUND, "Attempt not found"),
  HINT_NOT_AVAILABLE(HttpStatus.NOT_FOUND, "No hint for this question"),
  MODEL_NOT_FOUND(HttpStatus.NOT_FOUND, "Model not found"),
  // 405 / 406 / 413 / 415
  METHOD_NOT_ALLOWED(HttpStatus.METHOD_NOT_ALLOWED, "Method not allowed"),
  NOT_ACCEPTABLE(HttpStatus.NOT_ACCEPTABLE, "Not acceptable"),
  PAYLOAD_TOO_LARGE(HttpStatus.CONTENT_TOO_LARGE, "Payload too large"),
  UNSUPPORTED_MEDIA_TYPE(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "Unsupported media type"),
  // 409
  CONFIRMATION_REQUIRED(HttpStatus.CONFLICT, "Confirmation required"),
  JOB_ALREADY_RUNNING(HttpStatus.CONFLICT, "Job already running"),
  PROJECT_NOT_READY(HttpStatus.CONFLICT, "Project not ready"),
  FILE_SENSITIVE(HttpStatus.CONFLICT, "Sensitive file"),
  PATH_ARCHIVED(HttpStatus.CONFLICT, "Learning path archived"),
  JOB_NOT_RESUMABLE(HttpStatus.CONFLICT, "Job not resumable"),
  QUIZ_NOT_READY(HttpStatus.CONFLICT, "Quiz not ready"),
  ATTEMPT_ALREADY_SUBMITTED(HttpStatus.CONFLICT, "Attempt already submitted"),
  ATTEMPT_NOT_SUBMITTED(HttpStatus.CONFLICT, "Attempt not submitted yet"),
  NOT_ENOUGH_MASTERY_DATA(HttpStatus.CONFLICT, "No weak areas yet"),
  // 412
  SETTINGS_VERSION_CONFLICT(HttpStatus.PRECONDITION_FAILED, "Settings changed meanwhile"),
  // 422
  IDEMPOTENCY_KEY_REUSED(HttpStatus.UNPROCESSABLE_CONTENT, "Idempotency key reused"),
  MODEL_NOT_INSTALLED(HttpStatus.UNPROCESSABLE_CONTENT, "Model not installed"),
  MODEL_INCOMPATIBLE(HttpStatus.UNPROCESSABLE_CONTENT, "Model not suitable for this task"),
  OLLAMA_URL_INVALID(HttpStatus.UNPROCESSABLE_CONTENT, "Invalid Ollama address"),
  // 429
  GENERATION_BUSY(HttpStatus.TOO_MANY_REQUESTS, "Another AI task is running", true),
  // 5xx
  AI_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "AI unavailable", true),
  AI_BUSY(HttpStatus.SERVICE_UNAVAILABLE, "Ollama is busy", true),
  AI_ERROR(HttpStatus.BAD_GATEWAY, "AI error", true),
  GENERATION_TIMEOUT(HttpStatus.GATEWAY_TIMEOUT, "The model took too long", true),
  GENERATION_INTERRUPTED(HttpStatus.BAD_GATEWAY, "Generation interrupted", true),
  INVALID_OUTPUT(HttpStatus.BAD_GATEWAY, "Model output could not be verified", true),
  CONTEXT_TOO_LARGE(HttpStatus.UNPROCESSABLE_CONTENT, "Request too large for the model"),
  NO_CONCEPTS(HttpStatus.UNPROCESSABLE_CONTENT, "No concepts to teach were found"),
  MODEL_LOAD_FAILED(HttpStatus.BAD_GATEWAY, "Model could not be loaded", true),
  STORAGE_FULL(HttpStatus.INSUFFICIENT_STORAGE, "Storage full"),
  IMPORT_TOO_LARGE(HttpStatus.CONTENT_TOO_LARGE, "Archive too large"),
  ZIP_INVALID(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "Not a valid ZIP archive"),
  ZIP_EMPTY(HttpStatus.UNPROCESSABLE_CONTENT, "Archive contains no files"),
  ZIP_UNSAFE_PATH(HttpStatus.UNPROCESSABLE_CONTENT, "Unsafe path in archive"),
  ZIP_TOO_MANY_ENTRIES(HttpStatus.UNPROCESSABLE_CONTENT, "Too many files in archive"),
  ZIP_TOO_LARGE(HttpStatus.UNPROCESSABLE_CONTENT, "Archive too large when extracted"),
  ZIP_BOMB_SUSPECTED(HttpStatus.UNPROCESSABLE_CONTENT, "Suspicious compression ratio"),
  GITHUB_URL_INVALID(HttpStatus.UNPROCESSABLE_CONTENT, "Not a GitHub repository URL"),
  GITHUB_NOT_FOUND(HttpStatus.NOT_FOUND, "Repository not found or private"),
  GITHUB_RATE_LIMITED(HttpStatus.TOO_MANY_REQUESTS, "GitHub rate limit reached", true),
  GITHUB_UNAVAILABLE(HttpStatus.BAD_GATEWAY, "GitHub unavailable", true),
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
