package com.codementor.ai.internal;

import com.codementor.shared.ApiException;
import com.codementor.shared.ErrorCode;
import java.net.URI;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Ollama URL rules (SECURITY_ARCHITECTURE.md §11): http(s) only, host and optional port, no
 * credentials, path, query or fragment. "Local" means this computer: loopback names/addresses, or
 * {@code host.docker.internal} (the host machine when CodeMentor runs in Docker).
 */
final class UrlRules {

  private static final Pattern SHAPE = Pattern.compile("^https?://[^/@\\s?#]+(:\\d{1,5})?/?$");

  private UrlRules() {}

  /** Normalises and validates a base URL, or throws {@code OLLAMA_URL_INVALID}. */
  static String validate(String raw) {
    String url = raw == null ? "" : raw.trim();
    if (!SHAPE.matcher(url).matches()) {
      throw invalid();
    }
    try {
      URI uri = URI.create(url);
      if (uri.getHost() == null || uri.getUserInfo() != null) {
        throw invalid();
      }
      int port = uri.getPort();
      if (port == 0 || port > 65535) {
        throw invalid();
      }
    } catch (IllegalArgumentException e) {
      throw invalid();
    }
    return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
  }

  static boolean isLocal(String url) {
    try {
      String host = URI.create(url).getHost();
      if (host == null) {
        return false;
      }
      host = host.toLowerCase(Locale.ROOT);
      if (host.startsWith("[") && host.endsWith("]")) {
        host = host.substring(1, host.length() - 1);
      }
      return host.equals("localhost")
          || host.equals("::1")
          || host.equals("host.docker.internal")
          || host.matches("127(\\.\\d{1,3}){3}");
    } catch (IllegalArgumentException e) {
      return false;
    }
  }

  private static ApiException invalid() {
    return new ApiException(
        ErrorCode.OLLAMA_URL_INVALID,
        "Enter an address like http://localhost:11434 (no user name, password or path).");
  }
}
