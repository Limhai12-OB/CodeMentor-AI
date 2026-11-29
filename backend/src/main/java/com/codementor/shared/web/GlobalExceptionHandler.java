package com.codementor.shared.web;

import com.codementor.shared.ApiException;
import com.codementor.shared.Correlation;
import com.codementor.shared.ErrorCode;
import com.codementor.shared.ProblemResponses;
import com.codementor.shared.UnhandledErrorOccurred;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import java.net.URI;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.lang.Nullable;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * Maps every exception to RFC 9457 Problem Details with a stable {@code code} (API_CONTRACTS.md
 * §2.4). Stack traces never reach the client; unexpected errors are logged once with the
 * correlation ID and announced as {@link UnhandledErrorOccurred}.
 */
@RestControllerAdvice
class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

  private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

  private final ApplicationEventPublisher events;

  GlobalExceptionHandler(ApplicationEventPublisher events) {
    this.events = events;
  }

  @ExceptionHandler(ApiException.class)
  ResponseEntity<ProblemDetail> handleApi(ApiException ex, HttpServletRequest request) {
    ProblemDetail body =
        ProblemResponses.problem(ex.code(), ex.detail(), ex.hint(), ex.properties());
    body.setInstance(URI.create(request.getRequestURI()));
    return ResponseEntity.status(ex.code().status()).body(body);
  }

  /**
   * Upload over the multipart limit (configured from {@code codementor.import.max-upload-bytes}).
   */
  @Override
  protected ResponseEntity<Object> handleMaxUploadSizeExceededException(
      org.springframework.web.multipart.MaxUploadSizeExceededException ex,
      org.springframework.http.HttpHeaders headers,
      org.springframework.http.HttpStatusCode status,
      org.springframework.web.context.request.WebRequest request) {
    ProblemDetail body =
        ProblemResponses.problem(
            ErrorCode.IMPORT_TOO_LARGE,
            "The archive is larger than the upload limit.",
            "Remove build output, dependencies (node_modules, target) and large assets, then try again.",
            java.util.Map.of());
    return ResponseEntity.status(ErrorCode.IMPORT_TOO_LARGE.status()).body(body);
  }

  @ExceptionHandler(ConstraintViolationException.class)
  ResponseEntity<ProblemDetail> handleConstraintViolation(
      ConstraintViolationException ex, HttpServletRequest request) {
    List<Map<String, String>> errors =
        ex.getConstraintViolations().stream()
            .map(v ->
                Map.of(
                    "field", lastNode(v.getPropertyPath().toString()),
                    "code", "INVALID",
                    "message", v.getMessage()))
            .toList();
    ProblemDetail body =
        ProblemResponses.problem(
            ErrorCode.VALIDATION_FAILED,
            "Request contains invalid parameters.",
            null,
            Map.of("errors", errors));
    body.setInstance(URI.create(request.getRequestURI()));
    return ResponseEntity.badRequest().body(body);
  }

  @ExceptionHandler(Exception.class)
  ResponseEntity<ProblemDetail> handleUnexpected(Exception ex, HttpServletRequest request) {
    String source = request.getMethod() + " " + request.getRequestURI();
    log.error("Unhandled error on {}", source, ex);
    ProblemDetail body =
        ProblemResponses.problem(
            ErrorCode.INTERNAL_ERROR,
            "Something went wrong on our side.",
            "Try again. If it keeps happening, check the backend log for the correlation ID.",
            Map.of());
    body.setInstance(URI.create(request.getRequestURI()));
    events.publishEvent(
        new UnhandledErrorOccurred(
            ErrorCode.INTERNAL_ERROR.name(),
            Correlation.current(),
            source,
            ex.getClass().getName()));
    return ResponseEntity.internalServerError().body(body);
  }

  /** Field-level validation errors for {@code @Valid} request bodies. */
  @Override
  protected ResponseEntity<Object> handleMethodArgumentNotValid(
      MethodArgumentNotValidException ex,
      HttpHeaders headers,
      HttpStatusCode status,
      WebRequest request) {
    List<Map<String, String>> errors =
        ex.getBindingResult().getFieldErrors().stream()
            .map(fe ->
                Map.of(
                    "field", fe.getField(),
                    "code", fe.getCode() == null ? "INVALID" : fe.getCode().toUpperCase(),
                    "message",
                        fe.getDefaultMessage() == null ? "Invalid value" : fe.getDefaultMessage()))
            .toList();
    ProblemDetail body =
        ProblemResponses.problem(
            ErrorCode.VALIDATION_FAILED,
            "Request contains invalid fields.",
            null,
            Map.of("errors", errors));
    return ResponseEntity.badRequest().body(body);
  }

  /** Enriches framework-raised problems (404, 405, 415, malformed JSON, ...) with our members. */
  @Override
  protected ResponseEntity<Object> handleExceptionInternal(
      Exception ex,
      @Nullable Object body,
      HttpHeaders headers,
      HttpStatusCode statusCode,
      WebRequest request) {
    ErrorCode code = ErrorCode.forStatus(statusCode.value());
    String detail =
        body instanceof ProblemDetail pd && pd.getDetail() != null ? pd.getDetail() : code.title();
    ProblemDetail problem = ProblemResponses.problem(code, detail, null, Map.of());
    problem.setStatus(statusCode.value());
    return ResponseEntity.status(statusCode).headers(headers).body(problem);
  }

  private static String lastNode(String path) {
    int dot = path.lastIndexOf('.');
    return dot >= 0 ? path.substring(dot + 1) : path;
  }
}
