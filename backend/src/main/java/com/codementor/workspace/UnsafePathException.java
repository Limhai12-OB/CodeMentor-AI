package com.codementor.workspace;

/**
 * A relative path that violates {@link PathRules}. {@code reason} is a short machine-readable key.
 */
public class UnsafePathException extends RuntimeException {

  private final String reason;

  public UnsafePathException(String reason, String message) {
    super(message);
    this.reason = reason;
  }

  public String reason() {
    return reason;
  }
}
