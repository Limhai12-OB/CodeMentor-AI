package com.codementor.ingestion.internal;

import com.codementor.ingestion.internal.GithubUrlValidator.GithubRepo;
import com.codementor.shared.ApiException;
import com.codementor.shared.ErrorCode;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Public GitHub access without credentials (SECURITY_ARCHITECTURE.md §5.2–5.3). Requests only go to
 * the configured API host; the archive redirect is followed manually and only to the allowed
 * download hosts (codeload.github.com). No cookies, generic User-Agent, bounded JSON, streamed
 * archive with the upload size limit.
 */
@Component
class GithubClient implements DisposableBean {

  record Resolved(
      String owner,
      String repo,
      String ref,
      String defaultBranch,
      String commitSha,
      @Nullable Long sizeKb) {}

  private static final Pattern SHA = Pattern.compile("^[0-9a-f]{40}$");
  private static final int MAX_REDIRECTS = 3;

  private final IngestionProperties.Github config;
  private final IngestionProperties properties;
  private final JsonMapper json;
  private final Clock clock;
  private final HttpClient http;
  private final URI apiBase;

  GithubClient(IngestionProperties properties, JsonMapper json, Clock clock) {
    this.properties = properties;
    this.config = properties.github();
    this.json = json;
    this.clock = clock;
    this.apiBase =
        URI.create(config.apiBase().endsWith("/") ? config.apiBase() : config.apiBase() + "/");
    this.http =
        HttpClient.newBuilder()
            .connectTimeout(config.connectTimeout())
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();
  }

  /** Resolves the requested ref (or the default branch) to a commit SHA. */
  Resolved resolve(GithubRepo repo) {
    JsonNode meta = getJson("repos/" + enc(repo.owner()) + "/" + enc(repo.repo()));
    String defaultBranch = meta.path("default_branch").asString("main");
    String owner = meta.path("owner").path("login").asString(repo.owner());
    String name = meta.path("name").asString(repo.repo());
    Long sizeKb = meta.hasNonNull("size") ? meta.get("size").asLong() : null;
    String ref = repo.ref() == null ? defaultBranch : repo.ref();
    JsonNode commit =
        getJson("repos/" + enc(repo.owner()) + "/" + enc(repo.repo()) + "/commits/" + encRef(ref));
    String sha = commit.path("sha").asString("");
    if (!SHA.matcher(sha).matches()) {
      throw new ApiException(
          ErrorCode.GITHUB_UNAVAILABLE,
          "GitHub returned an unexpected answer.",
          "Try again later.");
    }
    return new Resolved(owner, name, ref, defaultBranch, sha, sizeKb);
  }

  /** Downloads the zipball of a commit into {@code target} (size-limited, hashed). */
  ArchiveStore.Stored download(String owner, String repo, String sha, Path target) {
    if (!SHA.matcher(sha).matches()) {
      throw new IllegalArgumentException("commit SHA expected");
    }
    URI uri = apiBase.resolve("repos/" + enc(owner) + "/" + enc(repo) + "/zipball/" + sha);
    for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
      HttpResponse<InputStream> response =
          send(uri, HttpResponse.BodyHandlers.ofInputStream(), Duration.ofMinutes(10));
      int status = response.statusCode();
      if (status == 301 || status == 302 || status == 303 || status == 307 || status == 308) {
        closeQuietly(response.body());
        String location = response.headers().firstValue("Location").orElse("");
        uri = allowedRedirect(uri, location);
        continue;
      }
      if (status != 200) {
        closeQuietly(response.body());
        throw error(status, response.headers().map());
      }
      long declared = response.headers().firstValueAsLong("Content-Length").orElse(-1);
      if (declared > properties.maxUploadBytes()) {
        closeQuietly(response.body());
        throw ArchiveStore.tooLarge(properties.maxUploadBytes());
      }
      try (InputStream in = response.body()) {
        return ArchiveStore.store(in, target, properties.maxUploadBytes());
      } catch (IOException e) {
        throw unavailable();
      }
    }
    throw new ApiException(
        ErrorCode.GITHUB_UNAVAILABLE, "GitHub redirected too many times.", "Try again later.");
  }

  /** Only https redirects to an allowed download host are followed (SSRF defence). */
  URI allowedRedirect(URI from, String location) {
    URI next;
    try {
      next = from.resolve(location);
    } catch (IllegalArgumentException e) {
      throw unavailable();
    }
    boolean sameApiHost =
        next.getHost() != null
            && next.getHost().equals(apiBase.getHost())
            && next.getScheme().equals(apiBase.getScheme());
    boolean download =
        next.getHost() != null
            && config.downloadHosts().contains(next.getHost())
            && ("https".equals(next.getScheme()) || isTestHost(next))
            && next.getRawUserInfo() == null;
    if (!sameApiHost && !download) {
      throw new ApiException(
          ErrorCode.GITHUB_UNAVAILABLE,
          "GitHub redirected the download to an unexpected address; it wasn't followed.",
          "Try again later.");
    }
    return next;
  }

  private JsonNode getJson(String path) {
    HttpResponse<InputStream> response =
        send(
            apiBase.resolve(path), HttpResponse.BodyHandlers.ofInputStream(), config.readTimeout());
    try (InputStream in = response.body()) {
      if (response.statusCode() != 200) {
        throw error(response.statusCode(), response.headers().map());
      }
      byte[] bytes = in.readNBytes((int) config.maxJsonBytes() + 1);
      if (bytes.length > config.maxJsonBytes()) {
        throw new ApiException(
            ErrorCode.GITHUB_UNAVAILABLE,
            "GitHub's answer was unexpectedly large.",
            "Try again later.");
      }
      return json.readTree(bytes);
    } catch (IOException | RuntimeException e) {
      if (e instanceof ApiException api) {
        throw api;
      }
      throw unavailable();
    }
  }

  private <T> HttpResponse<T> send(URI uri, HttpResponse.BodyHandler<T> handler, Duration timeout) {
    HttpRequest request =
        HttpRequest.newBuilder(uri)
            .timeout(timeout)
            .header("User-Agent", "CodeMentor-AI")
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .GET()
            .build();
    try {
      return http.send(request, handler);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw unavailable();
    } catch (IOException e) {
      throw unavailable();
    }
  }

  ApiException error(int status, Map<String, java.util.List<String>> headers) {
    Optional<String> remaining = first(headers, "x-ratelimit-remaining");
    if (status == 429 || (status == 403 && remaining.map("0"::equals).orElse(false))) {
      long retryAfter = retryAfterSeconds(headers);
      String when =
          retryAfter > 0 ? "in about " + Math.max(1, (retryAfter + 59) / 60) + " min" : "later";
      return new ApiException(
          ErrorCode.GITHUB_RATE_LIMITED,
          "GitHub rate limit reached. Retry " + when + ".",
          "Anonymous access allows 60 requests per hour. Wait, or upload the project as a ZIP.",
          Map.of("retryAfterSeconds", retryAfter));
    }
    if (status == 404 || status == 403 || status == 401 || status == 451) {
      return new ApiException(
          ErrorCode.GITHUB_NOT_FOUND,
          "Repository, branch or tag not found, or the repository is private.",
          "Only public repositories can be imported. Check the URL or upload a ZIP.");
    }
    return unavailable();
  }

  private long retryAfterSeconds(Map<String, java.util.List<String>> headers) {
    Optional<String> retry = first(headers, "retry-after");
    if (retry.isPresent()) {
      try {
        return Math.max(0, Long.parseLong(retry.get().trim()));
      } catch (NumberFormatException ignored) {
        // fall through
      }
    }
    return first(headers, "x-ratelimit-reset")
        .map(v -> {
          try {
            return Math.max(0, Long.parseLong(v.trim()) - Instant.now(clock).getEpochSecond());
          } catch (NumberFormatException e) {
            return 0L;
          }
        })
        .orElse(0L);
  }

  private static Optional<String> first(Map<String, java.util.List<String>> headers, String name) {
    return headers.entrySet().stream()
        .filter(
            e -> e.getKey() != null && e.getKey().equalsIgnoreCase(name) && !e.getValue().isEmpty())
        .map(e -> e.getValue().getFirst())
        .findFirst();
  }

  /** Plain-http download hosts are only allowed for loopback test servers. */
  private static boolean isTestHost(URI uri) {
    return "http".equals(uri.getScheme())
        && ("127.0.0.1".equals(uri.getHost()) || "localhost".equals(uri.getHost()));
  }

  private static ApiException unavailable() {
    return new ApiException(
        ErrorCode.GITHUB_UNAVAILABLE,
        "GitHub couldn't be reached.",
        "Check your internet connection and try again, or upload the project as a ZIP.");
  }

  private static String enc(String segment) {
    return URLEncoder.encode(segment, StandardCharsets.UTF_8).replace("+", "%20");
  }

  private static String encRef(String ref) {
    StringBuilder out = new StringBuilder();
    for (String part : ref.split("/")) {
      if (!out.isEmpty()) {
        out.append("%2F");
      }
      out.append(enc(part));
    }
    return out.toString();
  }

  private static void closeQuietly(InputStream in) {
    try {
      in.close();
    } catch (IOException ignored) {
      // nothing to do
    }
  }

  @Override
  public void destroy() {
    http.close();
  }
}
