package com.codementor.shared;

import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.MDC;

/** Correlation-ID conventions shared by the web layer, logging and error handling. */
public final class Correlation {

  /** Request/response header carrying the correlation ID. */
  public static final String HEADER = "X-Correlation-Id";

  /** MDC key used in log patterns. */
  public static final String MDC_KEY = "correlationId";

  private static final Pattern VALID = Pattern.compile("[A-Za-z0-9-]{1,64}");

  private Correlation() {}

  /** Returns the client-supplied ID if it is well-formed, otherwise a new random ID. */
  public static String acceptOrGenerate(String candidate) {
    if (candidate != null && VALID.matcher(candidate).matches()) {
      return candidate;
    }
    return UUID.randomUUID().toString();
  }

  /** Correlation ID of the current request or job, or {@code null} outside one. */
  public static String current() {
    return MDC.get(MDC_KEY);
  }
}
