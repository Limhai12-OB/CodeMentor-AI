package com.codementor.security.internal;

import com.codementor.shared.CodeMentorProperties;
import com.codementor.shared.ErrorCode;
import com.codementor.shared.ProblemResponses;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.json.JsonMapper;

/**
 * Rejects requests whose {@code Host} is not an allowed local name. Defeats DNS-rebinding attacks
 * in which a malicious website resolves its own domain to 127.0.0.1 (SECURITY_ARCHITECTURE.md §8).
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
class HostAllowListFilter extends OncePerRequestFilter {

  private final Set<String> allowedHosts;
  private final JsonMapper json;

  HostAllowListFilter(CodeMentorProperties properties, JsonMapper json) {
    this.allowedHosts =
        properties.server().allowedHosts().stream()
            .map(HostAllowListFilter::normalize)
            .collect(Collectors.toUnmodifiableSet());
    this.json = json;
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    String host = normalize(request.getServerName());
    if (!allowedHosts.contains(host)) {
      ProblemResponses.write(
          response,
          ErrorCode.HOST_NOT_ALLOWED,
          "Requests must be addressed to this computer (localhost).",
          request.getRequestURI(),
          json);
      return;
    }
    chain.doFilter(request, response);
  }

  static String normalize(String host) {
    String h = host == null ? "" : host.trim().toLowerCase(Locale.ROOT);
    if (h.startsWith("[") && h.endsWith("]")) {
      h = h.substring(1, h.length() - 1);
    }
    return h;
  }
}
