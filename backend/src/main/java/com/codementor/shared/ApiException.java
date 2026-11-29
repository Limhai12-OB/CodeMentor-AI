package com.codementor.shared;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Expected, user-facing failure. Rendered as Problem Details by the global exception handler. The
 * {@code detail} and {@code hint} must be safe to show to users: no stack traces, file contents or
 * secret values.
 */
public class ApiException extends RuntimeException {

  private final ErrorCode code;
  private final String hint;
  private final Map<String, Object> properties;

  public ApiException(ErrorCode code, String detail) {
    this(code, detail, null, Map.of());
  }

  public ApiException(ErrorCode code, String detail, String hint) {
    this(code, detail, hint, Map.of());
  }

  public ApiException(ErrorCode code, String detail, String hint, Map<String, Object> properties) {
    super(detail);
    this.code = Objects.requireNonNull(code);
    this.hint = hint;
    this.properties = Map.copyOf(new LinkedHashMap<>(properties));
  }

  public ErrorCode code() {
    return code;
  }

  public String detail() {
    return getMessage();
  }

  public String hint() {
    return hint;
  }

  /** Additional Problem Details members (e.g. the running job for JOB_ALREADY_RUNNING). */
  public Map<String, Object> properties() {
    return properties;
  }
}
