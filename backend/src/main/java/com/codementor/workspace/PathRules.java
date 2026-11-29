package com.codementor.workspace;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Syntactic rules for project-relative paths (SECURITY_ARCHITECTURE.md §3–4). Used both for archive
 * entry names during extraction and for paths requested through the API, so both sides agree on
 * what a valid path is.
 */
public final class PathRules {

  public static final int MAX_LENGTH = 1024;
  public static final int MAX_DEPTH = 64;
  public static final int MAX_SEGMENT_LENGTH = 255;

  private static final Pattern DRIVE = Pattern.compile("^[A-Za-z]:");
  private static final Pattern WINDOWS_RESERVED =
      Pattern.compile("(?i)^(con|prn|aux|nul|com[0-9]|lpt[0-9])(\\..*)?$");

  private PathRules() {}

  /**
   * Normalises a relative path: {@code \} → {@code /}, strips {@code ./} and trailing {@code /},
   * Unicode NFC. Rejects NUL and control characters, absolute paths, drive letters, {@code ..}
   * segments, empty results, and paths that are too long or too deep.
   *
   * @return the normalised path (never starting or ending with {@code /})
   * @throws UnsafePathException if the path is unsafe
   */
  public static String normalize(String raw) {
    if (raw == null) {
      throw new UnsafePathException("EMPTY", "Empty path");
    }
    for (int i = 0; i < raw.length(); i++) {
      char c = raw.charAt(i);
      if (c < 0x20 || c == 0x7f) {
        throw new UnsafePathException("CONTROL_CHARACTER", "Path contains a control character");
      }
    }
    String p = Normalizer.normalize(raw.replace('\\', '/'), Normalizer.Form.NFC);
    if (p.startsWith("/") || DRIVE.matcher(p).find() || p.startsWith("//")) {
      throw new UnsafePathException("ABSOLUTE", "Absolute path: " + abbreviate(raw));
    }
    StringBuilder out = new StringBuilder();
    int depth = 0;
    for (String segment : p.split("/")) {
      if (segment.isEmpty() || segment.equals(".")) {
        continue;
      }
      if (segment.equals("..")) {
        throw new UnsafePathException(
            "PARENT_SEGMENT", "Path escapes its folder: " + abbreviate(raw));
      }
      if (segment.length() > MAX_SEGMENT_LENGTH) {
        throw new UnsafePathException("TOO_LONG", "File name too long: " + abbreviate(raw));
      }
      if (++depth > MAX_DEPTH) {
        throw new UnsafePathException("TOO_DEEP", "Path nested too deeply: " + abbreviate(raw));
      }
      if (!out.isEmpty()) {
        out.append('/');
      }
      out.append(segment);
    }
    if (out.isEmpty()) {
      throw new UnsafePathException("EMPTY", "Empty path");
    }
    if (out.length() > MAX_LENGTH) {
      throw new UnsafePathException("TOO_LONG", "Path too long: " + abbreviate(raw));
    }
    return out.toString();
  }

  /** Name segments Windows can't create (CON, NUL, COM1, …); such files are skipped, not fatal. */
  public static boolean hasWindowsReservedSegment(String normalized) {
    for (String segment : normalized.split("/")) {
      if (WINDOWS_RESERVED.matcher(segment).matches()
          || segment.endsWith(".")
          || segment.endsWith(" ")) {
        return true;
      }
    }
    return false;
  }

  public static String parent(String normalized) {
    int i = normalized.lastIndexOf('/');
    return i < 0 ? "" : normalized.substring(0, i);
  }

  public static String name(String normalized) {
    return normalized.substring(normalized.lastIndexOf('/') + 1);
  }

  public static String caseKey(String normalized) {
    return normalized.toLowerCase(Locale.ROOT);
  }

  /** For messages: printable, at most 120 characters, never the full untrusted string. */
  public static String abbreviate(String raw) {
    String printable = raw.replaceAll("[\\p{Cntrl}]", "?");
    return printable.length() <= 120 ? printable : printable.substring(0, 117) + "...";
  }
}
