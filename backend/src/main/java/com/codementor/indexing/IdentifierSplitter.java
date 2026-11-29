package com.codementor.indexing;

import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Splits code identifiers for full-text search (INDEXING_STRATEGY.md §3.1): {@code getPetById} →
 * {@code get pet by id getpetbyid}, {@code snake_case_name} → {@code snake case name
 * snake_case_name}, paths on {@code / . - _}. Used both when indexing and when querying, so "pet by
 * id" finds {@code getPetById}.
 */
public final class IdentifierSplitter {

  private static final Pattern TOKEN = Pattern.compile("[A-Za-z][A-Za-z0-9_]*|[0-9]+");
  private static final Pattern CAMEL =
      Pattern.compile("(?<=[a-z0-9])(?=[A-Z])|(?<=[A-Z])(?=[A-Z][a-z])|_|-|\\.");

  private IdentifierSplitter() {}

  /** Lower-cased words of a text: each identifier, its parts, and the joined original. */
  public static String split(String text) {
    Set<String> out = new LinkedHashSet<>();
    Matcher m = TOKEN.matcher(text);
    while (m.find()) {
      String token = m.group();
      String lower = token.toLowerCase(Locale.ROOT);
      String[] parts = CAMEL.split(token);
      if (parts.length > 1) {
        for (String part : parts) {
          if (!part.isEmpty()) out.add(part.toLowerCase(Locale.ROOT));
        }
      }
      out.add(lower);
    }
    return String.join(" ", out);
  }

  /** Identifier-like tokens of a query (for exact symbol lookup): camelCase, snake_case, dotted. */
  public static Set<String> identifiers(String query) {
    Set<String> out = new LinkedHashSet<>();
    for (String raw : query.split("[\\s,;:()\"'`]+")) {
      for (String piece : raw.split("[.#]")) {
        if (piece.length() >= 3
            && piece.matches("[A-Za-z_][A-Za-z0-9_]*")
            && (piece.matches(".*[a-z][A-Z].*")
                || piece.contains("_")
                || Character.isUpperCase(piece.charAt(0))
                || raw.contains("."))) {
          out.add(piece.toLowerCase(Locale.ROOT));
        }
      }
    }
    return out;
  }
}
