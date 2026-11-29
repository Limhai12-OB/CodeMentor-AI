package com.codementor.security.internal.logging;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Patterns applied to log output. Starts with high-confidence token formats; the Phase 3 secret
 * scanner adds its rules via {@link #register(String, Pattern)}.
 */
public final class LogMaskingPatterns {

  private record Rule(String name, Pattern pattern) {}

  private static final List<Rule> RULES =
      new CopyOnWriteArrayList<>(
          List.of(
              new Rule(
                  "PRIVATE_KEY",
                  Pattern.compile(
                      "-----BEGIN [A-Z ]*PRIVATE KEY-----[\\s\\S]*?(-----END [A-Z ]*PRIVATE KEY-----|$)")),
              new Rule("AWS_ACCESS_KEY", Pattern.compile("\\b(AKIA|ASIA)[0-9A-Z]{16}\\b")),
              new Rule(
                  "GITHUB_TOKEN",
                  Pattern.compile(
                      "\\b(gh[pousr]_[A-Za-z0-9]{36,}|github_pat_[A-Za-z0-9_]{60,})\\b")),
              new Rule("SLACK_TOKEN", Pattern.compile("\\bxox[abposr]-[A-Za-z0-9-]{10,}\\b")),
              new Rule("JDBC_PASSWORD", Pattern.compile("(?i)(password=)[^&\\s;]+"))));

  private LogMaskingPatterns() {}

  public static void register(String name, Pattern pattern) {
    RULES.add(new Rule(name, pattern));
  }

  public static String mask(String message) {
    if (message == null || message.isEmpty()) {
      return message;
    }
    String result = message;
    for (Rule rule : RULES) {
      Matcher m = rule.pattern().matcher(result);
      if (m.find()) {
        result =
            rule.name().equals("JDBC_PASSWORD")
                ? m.replaceAll("$1«masked»")
                : m.replaceAll("«masked:" + rule.name() + "»");
      }
    }
    return result;
  }
}
