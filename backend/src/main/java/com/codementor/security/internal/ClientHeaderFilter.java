package com.codementor.security.internal;

import com.codementor.shared.ApiPaths;
import com.codementor.shared.CodeMentorProperties;
import com.codementor.shared.ErrorCode;
import com.codementor.shared.ProblemResponses;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Set;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.json.JsonMapper;

/**
 * CSRF defence for the cookie-less local API: every mutating {@code /api/**} request must carry
 * {@code X-CodeMentor-Client: web} (a cross-site page cannot add custom headers without a CORS
 * preflight, which fails for foreign origins) and, if it sends an {@code Origin}, it must be an
 * allowed one (SECURITY_ARCHITECTURE.md §8).
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 20)
class ClientHeaderFilter extends OncePerRequestFilter {

  static final String HEADER = "X-CodeMentor-Client";
  static final String EXPECTED = "web";
  private static final Set<String> SAFE_METHODS = Set.of("GET", "HEAD", "OPTIONS", "TRACE");

  private final Set<String> allowedOrigins;
  private final JsonMapper json;

  ClientHeaderFilter(CodeMentorProperties properties, JsonMapper json) {
    this.allowedOrigins = Set.copyOf(properties.cors().allowedOrigins());
    this.json = json;
  }

  @Override
  protected boolean shouldNotFilter(HttpServletRequest request) {
    return SAFE_METHODS.contains(request.getMethod())
        || !request.getRequestURI().startsWith(ApiPaths.V1 + "/");
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    String origin = request.getHeader("Origin");
    if (origin != null && !allowedOrigins.contains(origin)) {
      ProblemResponses.write(
          response,
          ErrorCode.ORIGIN_NOT_ALLOWED,
          "This request came from a page that is not the CodeMentor app.",
          request.getRequestURI(),
          json);
      return;
    }
    if (!EXPECTED.equals(request.getHeader(HEADER))) {
      ProblemResponses.write(
          response,
          ErrorCode.CSRF_HEADER_MISSING,
          "Mutating requests must include the header " + HEADER + ": " + EXPECTED + ".",
          request.getRequestURI(),
          json);
      return;
    }
    chain.doFilter(request, response);
  }
}
