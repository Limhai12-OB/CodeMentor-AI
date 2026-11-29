package com.codementor.shared;

import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import tools.jackson.databind.json.JsonMapper;

/**
 * Builds RFC 9457 Problem Details with CodeMentor's extension members ({@code code}, {@code
 * correlationId}, {@code retryable}, {@code hint}). Used by the global exception handler and by
 * servlet filters that reject requests before they reach a controller.
 */
public final class ProblemResponses {

  private ProblemResponses() {}

  public static ProblemDetail problem(
      ErrorCode code, String detail, String hint, Map<String, Object> extra) {
    ProblemDetail problem = ProblemDetail.forStatusAndDetail(code.status(), detail);
    problem.setType(URI.create(code.typeUri()));
    problem.setTitle(code.title());
    problem.setProperty("code", code.name());
    problem.setProperty("correlationId", Correlation.current());
    problem.setProperty("retryable", code.retryable());
    if (hint != null) {
      problem.setProperty("hint", hint);
    }
    extra.forEach(problem::setProperty);
    return problem;
  }

  /** Writes a problem directly to a servlet response (for filters). */
  public static void write(
      HttpServletResponse response, ErrorCode code, String detail, String instance, JsonMapper json)
      throws IOException {
    ProblemDetail problem = problem(code, detail, null, Map.of());
    problem.setInstance(URI.create(instance));
    response.setStatus(code.status().value());
    response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
    response.setCharacterEncoding(StandardCharsets.UTF_8.name());
    response.getWriter().write(json.writeValueAsString(problem));
  }
}
