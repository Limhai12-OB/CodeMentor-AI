package com.codementor.ingestion.internal;

import com.codementor.shared.ApiException;
import com.codementor.shared.ErrorCode;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * Validates a GitHub repository URL before any network I/O (SECURITY_ARCHITECTURE.md §5.1). Only
 * {@code https://github.com/{owner}/{repo}[.git][/tree/{ref}]} is accepted; the backend then builds
 * API URLs itself and never fetches a user-supplied URL.
 */
final class GithubUrlValidator {

  /** A validated repository coordinate. {@code ref} is null for the default branch. */
  record GithubRepo(String owner, String repo, @Nullable String ref) {
    String canonicalUrl() {
      return "https://github.com/" + owner + "/" + repo;
    }
  }

  private static final Pattern PATH =
      Pattern.compile(
          "^/(?<owner>[A-Za-z0-9](?:[A-Za-z0-9-]{0,38}))/(?<repo>[A-Za-z0-9._-]{1,100}?)(?:\\.git)?"
              + "(?:/tree/(?<ref>[A-Za-z0-9._/-]{1,255}))?/?$");

  private GithubUrlValidator() {}

  static GithubRepo validate(@Nullable String raw) {
    if (raw == null || raw.isBlank() || raw.length() > 500) {
      throw invalid();
    }
    String url = raw.strip();
    for (char c : url.toCharArray()) {
      if (c <= 0x20 || c >= 0x7f) {
        throw invalid(); // whitespace, control or non-ASCII (IDN look-alikes)
      }
    }
    URI uri;
    try {
      uri = new URI(url);
    } catch (URISyntaxException e) {
      throw invalid();
    }
    if (!"https".equals(uri.getScheme())
        || !"github.com".equals(uri.getRawAuthority())
        || uri.getRawUserInfo() != null
        || uri.getPort() != -1
        || uri.getRawQuery() != null
        || uri.getRawFragment() != null
        || uri.getRawPath() == null) {
      throw invalid();
    }
    Matcher m = PATH.matcher(uri.getRawPath());
    if (!m.matches()) {
      throw invalid();
    }
    String repo = m.group("repo");
    String ref = m.group("ref");
    if (repo.equals(".") || repo.equals("..") || repo.endsWith(".")) {
      throw invalid();
    }
    if (ref != null) {
      if (ref.endsWith("/")) {
        ref = ref.substring(0, ref.length() - 1);
      }
      for (String segment : ref.split("/")) {
        if (segment.isEmpty() || segment.equals(".") || segment.equals("..")) {
          throw invalid();
        }
      }
    }
    return new GithubRepo(m.group("owner"), repo, ref);
  }

  private static ApiException invalid() {
    return new ApiException(
        ErrorCode.GITHUB_URL_INVALID,
        "Enter a public GitHub repository URL like https://github.com/owner/repo.",
        "Branch or tag: https://github.com/owner/repo/tree/branch-name");
  }
}
