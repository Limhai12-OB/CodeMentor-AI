package com.codementor.grounding;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * Validates citations in model output against the evidence of one request (AI_ARCHITECTURE.md
 * §11.2, PROMPT_DESIGN.md §6; AC-DD-03). Pure: everything it needs is passed in.
 *
 * <p>Accepted forms: {@code [E3]}, {@code [E3:25-30]}, {@code [E3:25]} (one line), {@code
 * [path/File.java:25-30]}, and lists such as {@code [E1, E3:5-9]}. Valid ones become canonical
 * markers {@code {{cite:fileId:start-end}}}; invalid ones are removed and counted. Brackets that
 * don't look like citations (markdown links, {@code arr[0]}) pass through unchanged. Any {@code
 * {{…}}} marker the model writes itself is removed, so only validated markers ever reach the
 * client.
 *
 * <p>{@link #stream()} applies the same rules incrementally: text is released as soon as it can't
 * be part of an unfinished citation, and each citation as soon as its closing bracket arrives.
 */
public final class CitationValidator {

  /** A project file as the path form needs it. */
  public record FileRef(UUID fileId, String path, int lineCount, boolean citable) {}

  /** One displayed citation. {@code evidenceId} is null for the path form. */
  public record Citation(
      UUID fileId,
      String path,
      int startLine,
      int endLine,
      @Nullable String evidenceId,
      boolean fromEvidence) {

    public String marker() {
      return "{{cite:" + fileId + ":" + startLine + "-" + endLine + "}}";
    }
  }

  /** A removed citation and why (logged with model and template by the caller). */
  public record Rejection(String token, String reason) {}

  /** A verbatim code excerpt inserted for an {@code {{excerpt:E#:a-b}}} placeholder (ADR-9). */
  public record Excerpt(String evidenceId, UUID fileId, String path, int startLine, int endLine) {}

  /**
   * Validated text, the distinct citations in order of appearance, excerpts, and the rejections.
   */
  public record Result(
      String text, List<Citation> citations, List<Rejection> rejections, List<Excerpt> excerpts) {}

  /** Longest bracket content still treated as a possible citation; longer is ordinary text. */
  static final int MAX_TOKEN = 400;

  private static final int NOT_A_TOKEN = -2;

  private static final Pattern EVIDENCE =
      Pattern.compile("E(\\d{1,4})(?::(\\d{1,7})(?:-(\\d{1,7}))?)?");
  private static final Pattern EXCERPT =
      Pattern.compile("\\{\\{excerpt:E(\\d{1,4}):(\\d{1,7})-(\\d{1,7})\\}\\}");
  private static final Pattern NUMBERED = Pattern.compile("^\\s*(\\d+) \\| ?(.*)$");
  private static final Pattern PATH =
      Pattern.compile("([^\\s\\[\\]:,]+):(\\d{1,7})(?:-(\\d{1,7}))?");

  private final Map<String, EvidenceBlock> evidence;
  private final Function<String, @Nullable FileRef> files;
  private final boolean excerpts;

  /**
   * @param evidence the request's evidence blocks
   * @param files resolves a project-relative path (exact match) to its file, or null
   */
  public CitationValidator(
      List<EvidenceBlock> evidence, Function<String, @Nullable FileRef> files) {
    this(evidence, files, false);
  }

  /**
   * @param excerpts whether {@code {{excerpt:E#:a-b}}} placeholders (lessons, LESSON_GENERATION.md
   *     §4.2) become the verbatim, already-masked lines of that evidence as a fenced code block
   *     plus its citation. Otherwise they are removed like any model-written marker.
   */
  public CitationValidator(
      List<EvidenceBlock> evidence, Function<String, @Nullable FileRef> files, boolean excerpts) {
    this.excerpts = excerpts;
    Map<String, EvidenceBlock> m = new LinkedHashMap<>();
    for (EvidenceBlock e : evidence) m.put(e.id(), e);
    this.evidence = Collections.unmodifiableMap(m);
    this.files = files;
  }

  /** Validates complete text (used for the final re-validation before caching). */
  public Result validate(String text) {
    Stream s = stream();
    String out = s.accept(text) + s.finish();
    return new Result(out, s.citations(), s.rejections(), s.excerpts());
  }

  public Stream stream() {
    return new Stream();
  }

  /** Incremental filter for one streamed answer. Not thread-safe. */
  public final class Stream {
    private final StringBuilder pending = new StringBuilder();
    private final Map<String, Citation> citations = new LinkedHashMap<>();
    private final List<Rejection> rejections = new ArrayList<>();
    private final List<Excerpt> excerptList = new ArrayList<>();

    /** Feeds a chunk; returns the text that is now safe to show. */
    public String accept(String chunk) {
      pending.append(chunk);
      return drain(false);
    }

    /** Ends the stream; an unfinished token is released as plain text (or dropped if a marker). */
    public String finish() {
      return drain(true);
    }

    public List<Citation> citations() {
      return List.copyOf(citations.values());
    }

    public List<Rejection> rejections() {
      return List.copyOf(rejections);
    }

    public List<Excerpt> excerpts() {
      return List.copyOf(excerptList);
    }

    private String drain(boolean end) {
      StringBuilder out = new StringBuilder();
      int i = 0;
      while (i < pending.length()) {
        char c = pending.charAt(i);
        if (c == '{' && i + 1 < pending.length() && pending.charAt(i + 1) == '{') {
          int close = pending.indexOf("}}", i + 2);
          if (close < 0) {
            if (end || pending.length() - i > MAX_TOKEN) {
              // An unclosed marker is never shown; drop its opening braces only.
              i += 2;
              continue;
            }
            break;
          }
          String token = pending.substring(i, close + 2);
          Matcher ex = EXCERPT.matcher(token);
          if (excerpts && ex.matches()) out.append(excerpt(ex, token));
          else rejections.add(new Rejection(token, "model-written marker"));
          i = close + 2;
          continue;
        }
        if (c == '{' && i + 1 == pending.length() && !end) break; // may become "{{"
        if (c == '[') {
          int close = indexOfClose(i);
          if (close == NOT_A_TOKEN) {
            out.append(c);
            i++;
            continue;
          }
          if (close < 0) {
            if (end || pending.length() - i > MAX_TOKEN) {
              out.append(c);
              i++;
              continue;
            }
            break;
          }
          out.append(resolve(pending.substring(i, close + 1)));
          i = close + 1;
          continue;
        }
        out.append(c);
        i++;
      }
      pending.delete(0, i);
      return out.toString();
    }

    /**
     * Closing bracket of the token at {@code open}; -1 if it may still arrive; {@link #NOT_A_TOKEN}
     * if a newline or nested '[' comes first (then '[' is ordinary text).
     */
    private int indexOfClose(int open) {
      for (int j = open + 1; j < pending.length() && j - open <= MAX_TOKEN; j++) {
        char ch = pending.charAt(j);
        if (ch == ']') return j;
        if (ch == '\n' || ch == '[') return NOT_A_TOKEN;
      }
      return -1;
    }

    /** A complete bracket token: citations become markers, anything else is returned as-is. */
    private String resolve(String token) {
      String inner = token.substring(1, token.length() - 1).strip();
      String[] parts = inner.split("\\s*[,;]\\s*");
      List<Object> parsed = new ArrayList<>();
      for (String p : parts) {
        Matcher e = EVIDENCE.matcher(p);
        Matcher f = PATH.matcher(p);
        if (e.matches()) parsed.add(e.toMatchResult());
        else if (f.matches() && (p.contains("/") || p.contains(".")))
          parsed.add(new PathPart(f.group(1), f.group(2), f.group(3)));
        else return token; // not a citation: ordinary text
      }
      StringBuilder out = new StringBuilder();
      for (Object o : parsed) {
        Citation c = o instanceof PathPart pp ? path(pp, token) : evidence((MatchResult) o, token);
        if (c != null) {
          citations.putIfAbsent(c.marker(), c);
          out.append(c.marker());
        }
      }
      return out.toString();
    }

    /** Verbatim lines of the evidence as a fenced block, then its citation; "" if invalid. */
    private String excerpt(Matcher m, String token) {
      EvidenceBlock b = evidence.get("E" + Integer.parseInt(m.group(1)));
      if (b == null) {
        reject(token, "unknown evidence id");
        return "";
      }
      int start = Integer.parseInt(m.group(2));
      int end = Integer.parseInt(m.group(3));
      if (start > end || start < b.startLine() || end > b.endLine()) {
        reject(token, "excerpt outside evidence " + b.id());
        return "";
      }
      StringBuilder code = new StringBuilder();
      for (String line : b.text().split("\n", -1)) {
        Matcher n = NUMBERED.matcher(line);
        if (!n.matches()) continue;
        int no = Integer.parseInt(n.group(1));
        if (no >= start && no <= end) code.append(n.group(2)).append('\n');
      }
      if (code.isEmpty()) {
        reject(token, "excerpt lines not in evidence " + b.id());
        return "";
      }
      // A fence longer than any backtick run in the code, so the excerpt can't close it.
      int longest = 0;
      Matcher ticks = TICKS.matcher(code);
      while (ticks.find()) longest = Math.max(longest, ticks.group().length());
      String fence = "`".repeat(Math.max(3, longest + 1));
      Citation c = new Citation(b.fileId(), b.path(), start, end, b.id(), true);
      citations.putIfAbsent(c.marker(), c);
      excerptList.add(new Excerpt(b.id(), b.fileId(), b.path(), start, end));
      return "\n\n" + fence + language(b.path()) + "\n" + code + fence + "\n" + c.marker() + "\n\n";
    }

    private @Nullable Citation evidence(MatchResult m, String token) {
      EvidenceBlock b = evidence.get("E" + Integer.parseInt(m.group(1)));
      if (b == null) return reject(token, "unknown evidence id");
      int start = b.startLine();
      int end = b.endLine();
      if (m.group(2) != null) {
        start = Integer.parseInt(m.group(2));
        // "[E1:9]" (one line) is common in model output; treat it as 9-9.
        end = m.group(3) == null ? start : Integer.parseInt(m.group(3));
        if (start > end || start < b.startLine() || end > b.endLine()) {
          return reject(token, "range outside evidence " + b.id());
        }
      }
      return new Citation(b.fileId(), b.path(), start, end, b.id(), true);
    }

    private @Nullable Citation path(PathPart p, String token) {
      String normalized = p.path().replaceFirst("^\\./", "").replaceFirst("^/+", "");
      if (normalized.contains("..")) return reject(token, "path traversal");
      FileRef f = files.apply(normalized);
      if (f == null) return reject(token, "unknown file");
      if (!f.citable()) return reject(token, "file not citable (sensitive or ignored)");
      int start = Integer.parseInt(p.start());
      int end = p.end() == null ? start : Integer.parseInt(p.end());
      if (start < 1 || start > end || end > f.lineCount())
        return reject(token, "range outside file");
      boolean fromEvidence = false;
      for (EvidenceBlock b : evidence.values()) {
        if (b.fileId().equals(f.fileId()) && start <= b.endLine() && end >= b.startLine()) {
          fromEvidence = true;
          break;
        }
      }
      return new Citation(f.fileId(), f.path(), start, end, null, fromEvidence);
    }

    private @Nullable Citation reject(String token, String reason) {
      rejections.add(new Rejection(token, reason));
      return null;
    }
  }

  private record PathPart(String path, String start, @Nullable String end) {}

  private static final Pattern TICKS = Pattern.compile("`+");

  /** A fence language hint from the file extension (display only). */
  static String language(String path) {
    String ext = path.substring(path.lastIndexOf('.') + 1).toLowerCase(java.util.Locale.ROOT);
    return switch (ext) {
      case "java",
          "kt",
          "js",
          "jsx",
          "ts",
          "tsx",
          "py",
          "go",
          "sql",
          "xml",
          "yaml",
          "yml",
          "json",
          "css",
          "html" ->
          ext;
      case "mjs", "cjs" -> "js";
      default -> "";
    };
  }
}
