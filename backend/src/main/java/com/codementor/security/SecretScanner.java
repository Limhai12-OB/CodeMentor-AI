package com.codementor.security;

import com.codementor.security.internal.logging.LogMaskingPatterns;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * Best-effort detection of secrets in imported projects (SECURITY_ARCHITECTURE.md §6.1, PRD
 * FR-013/FR-014). Filename rules and private-key blocks make a whole file sensitive; individual
 * token values are masked. Stateless and thread-safe.
 */
@Component
public class SecretScanner {

  private record TokenRule(String name, Pattern pattern, int group) {}

  private static final Pattern PRIVATE_KEY =
      Pattern.compile(
          "-----BEGIN (?:RSA |EC |OPENSSH |DSA |PGP |ENCRYPTED )?PRIVATE KEY( BLOCK)?-----");

  private static final List<TokenRule> TOKENS =
      List.of(
          new TokenRule("AWS_ACCESS_KEY", Pattern.compile("\\b((?:AKIA|ASIA)[0-9A-Z]{16})\\b"), 1),
          new TokenRule(
              "AWS_SECRET_KEY",
              Pattern.compile("(?i)aws_?secret_?access_?key\\W{0,5}[\"']?([A-Za-z0-9/+=]{40})\\b"),
              1),
          new TokenRule(
              "GITHUB_TOKEN",
              Pattern.compile("\\b(gh[pousr]_[A-Za-z0-9]{36,}|github_pat_[A-Za-z0-9_]{60,})\\b"),
              1),
          new TokenRule("SLACK_TOKEN", Pattern.compile("\\b(xox[abposr]-[A-Za-z0-9-]{10,})\\b"), 1),
          new TokenRule("GOOGLE_API_KEY", Pattern.compile("\\b(AIza[0-9A-Za-z_-]{35})\\b"), 1),
          new TokenRule(
              "STRIPE_KEY", Pattern.compile("\\b((?:sk|rk)_live_[0-9A-Za-z]{16,})\\b"), 1),
          new TokenRule(
              "JWT",
              Pattern.compile(
                  "\\b(eyJ[A-Za-z0-9_-]{8,}\\.eyJ[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{8,})"),
              1),
          new TokenRule(
              "URL_PASSWORD",
              Pattern.compile("[a-zA-Z][a-zA-Z0-9+.-]*://[^\\s:/@\"']+:([^\\s@/\"']{3,})@"),
              1));

  /** key = "literal" assignments (properties, YAML, JSON, code) to secret-sounding names. */
  private static final Pattern ASSIGNMENT =
      Pattern.compile(
          "(?i)([A-Za-z0-9_.-]*(?:pass(?:word|wd)?|secret|token|api[_-]?key|private[_-]?key|client[_-]?secret|auth)[A-Za-z0-9_.-]*)"
              + "[\"']?\\s*(?:=|:|=>)\\s*[\"']?([^\"'\\s,;]{12,})[\"']?");

  private static final Pattern PLACEHOLDER =
      Pattern.compile(
          "(?i)^(changeme.*|your[-_].*|.*example.*|.*placeholder.*|\\$\\{.*\\}|<.*>|x{3,}.*|\\*{3,}|test.*|dummy.*|sample.*|\\{\\{.*\\}\\})$");

  private static final List<String> SENSITIVE_EXACT =
      List.of(".env", ".npmrc", ".pypirc", ".netrc", ".htpasswd", ".git-credentials");
  private static final List<String> ENV_TEMPLATES =
      List.of(".env.example", ".env.sample", ".env.template");
  private static final List<String> SENSITIVE_EXTENSIONS =
      List.of(".pem", ".key", ".p12", ".pfx", ".jks", ".keystore");
  private static final List<String> SENSITIVE_PREFIXES =
      List.of("id_rsa", "id_dsa", "id_ecdsa", "id_ed25519");

  static {
    // The same token formats are masked in log output (§6.2 "Logs").
    // (private keys, AWS key IDs, GitHub and Slack tokens are already built into the log masker)
    for (TokenRule rule : TOKENS) {
      if (List.of("GOOGLE_API_KEY", "STRIPE_KEY", "JWT").contains(rule.name())) {
        LogMaskingPatterns.register(rule.name(), rule.pattern());
      }
    }
  }

  /**
   * Filename rule: returns e.g. {@code FILENAME:.env} when the name alone marks the file sensitive.
   */
  public Optional<String> sensitiveByName(String path) {
    String name = path.substring(path.lastIndexOf('/') + 1).toLowerCase(Locale.ROOT);
    if (ENV_TEMPLATES.contains(name)) {
      return Optional.empty(); // still content-scanned
    }
    if (SENSITIVE_EXACT.contains(name) || name.startsWith(".env.")) {
      return Optional.of("FILENAME:" + name);
    }
    for (String ext : SENSITIVE_EXTENSIONS) {
      if (name.endsWith(ext)) {
        return Optional.of("FILENAME:*" + ext);
      }
    }
    for (String prefix : SENSITIVE_PREFIXES) {
      if (name.startsWith(prefix)) {
        return Optional.of("FILENAME:" + prefix + "*");
      }
    }
    if ((name.startsWith("credentials") || name.startsWith("service-account"))
        && name.endsWith(".json")) {
      return Optional.of(
          "FILENAME:"
              + (name.startsWith("credentials") ? "credentials*.json" : "service-account*.json"));
    }
    if (name.contains(".tfstate")) {
      return Optional.of("FILENAME:*.tfstate");
    }
    if (name.startsWith("secrets.")) {
      return Optional.of("FILENAME:secrets.*");
    }
    return Optional.empty();
  }

  /** Scans decoded text: private key block → sensitive file; tokens/entropy → masked ranges. */
  public ContentScan scan(String text) {
    if (PRIVATE_KEY.matcher(text).find()) {
      return new ContentScan("CONTENT:PRIVATE_KEY", List.of());
    }
    List<MaskedRange> ranges = new ArrayList<>();
    List<int[]> bounds = lineBounds(text);
    for (int i = 0; i < bounds.size(); i++) {
      String line = text.substring(bounds.get(i)[0], bounds.get(i)[1]);
      if (line.length() > 10_000) {
        line = line.substring(0, 10_000); // minified or data lines: scan the start only
      }
      for (TokenRule rule : TOKENS) {
        Matcher m = rule.pattern().matcher(line);
        while (m.find()) {
          add(ranges, i + 1, m.start(rule.group()), m.end(rule.group()), rule.name());
        }
      }
      Matcher a = ASSIGNMENT.matcher(line);
      while (a.find()) {
        String value = a.group(2);
        if (!PLACEHOLDER.matcher(value).matches() && entropy(value) >= 3.5) {
          add(ranges, i + 1, a.start(2), a.end(2), "HIGH_ENTROPY_ASSIGNMENT");
        }
      }
    }
    ranges.sort(Comparator.comparingInt(MaskedRange::line).thenComparingInt(MaskedRange::startCol));
    return ranges.isEmpty() ? ContentScan.CLEAN : new ContentScan(null, List.copyOf(ranges));
  }

  /** Replaces masked spans with {@code «masked:RULE»}. Ranges must come from {@link #scan}. */
  public static String applyMasks(String text, List<MaskedRange> ranges) {
    if (ranges.isEmpty()) {
      return text;
    }
    List<int[]> bounds = lineBounds(text);
    StringBuilder out = new StringBuilder(text.length());
    int pos = 0; // absolute offset copied so far
    for (MaskedRange r : ranges) {
      if (r.line() < 1 || r.line() > bounds.size()) {
        continue;
      }
      int[] b = bounds.get(r.line() - 1);
      int start = Math.min(b[0] + Math.max(r.startCol(), 0), b[1]);
      int end = Math.min(b[0] + r.endCol(), b[1]);
      if (start < pos || end <= start) {
        continue;
      }
      out.append(text, pos, start).append("«masked:").append(r.rule()).append('»');
      pos = end;
    }
    return out.append(text, pos, text.length()).toString();
  }

  /** [start, end) offsets of each line without its terminator; \r\n, \n and \r all end a line. */
  static List<int[]> lineBounds(String text) {
    List<int[]> bounds = new ArrayList<>();
    int start = 0;
    for (int i = 0; i < text.length(); i++) {
      char c = text.charAt(i);
      if (c == '\n' || c == '\r') {
        bounds.add(new int[] {start, i});
        if (c == '\r' && i + 1 < text.length() && text.charAt(i + 1) == '\n') {
          i++;
        }
        start = i + 1;
      }
    }
    bounds.add(new int[] {start, text.length()});
    return bounds;
  }

  static double entropy(String s) {
    int[] counts = new int[128];
    int other = 0;
    for (char c : s.toCharArray()) {
      if (c < 128) counts[c]++;
      else other++;
    }
    double h = 0;
    for (int c : counts) {
      if (c > 0) {
        double p = (double) c / s.length();
        h -= p * Math.log(p) / Math.log(2);
      }
    }
    if (other > 0) {
      double p = (double) other / s.length();
      h -= p * Math.log(p) / Math.log(2);
    }
    return h;
  }

  private static void add(List<MaskedRange> ranges, int line, int start, int end, String rule) {
    for (MaskedRange r : ranges) {
      if (r.line() == line && start < r.endCol() && end > r.startCol()) {
        return; // overlapping: first rule wins
      }
    }
    ranges.add(new MaskedRange(line, start, end, rule));
  }
}
