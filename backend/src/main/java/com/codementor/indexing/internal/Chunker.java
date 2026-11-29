package com.codementor.indexing.internal;

import com.codementor.analysis.CodeFacts.SymbolFact;
import com.codementor.indexing.IdentifierSplitter;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;

/**
 * Syntax-aware chunking (RAG_SPECIFICATION.md §3, REPOSITORY_PROCESSING.md §7). Units in priority
 * order: small types whole; otherwise a class header (declaration, fields, member signatures) plus
 * one chunk per method/constructor (with its Javadoc and annotations), split at statement-like line
 * boundaries above 400 tokens with 3 lines of overlap; Markdown by heading; config files whole or
 * in windows; everything else (and files that failed to parse) in 60-line windows with 10 lines of
 * overlap. Input text is already masked; never splits by raw character count.
 */
final class Chunker {

  static final String VERSION = "chunker-1";
  static final int MAX_TOKENS = 400;
  static final int WINDOW = 60;
  static final int WINDOW_OVERLAP = 10;
  static final int PART_OVERLAP = 3;

  private static final Set<String> TYPE_KINDS =
      Set.of("CLASS", "INTERFACE", "ENUM", "RECORD", "ANNOTATION_TYPE", "TYPE_ALIAS");
  private static final Set<String> CALLABLE_KINDS =
      Set.of("METHOD", "CONSTRUCTOR", "FUNCTION", "COMPONENT");
  private static final Set<String> CONFIG_LANGUAGES =
      Set.of("properties", "yaml", "json", "xml", "toml", "ini", "dockerfile");

  /** A chunk before persistence. */
  record Draft(
      @Nullable UUID symbolId,
      @Nullable UUID parentSymbolId,
      String kind,
      String language,
      int startLine,
      int endLine,
      int part,
      int parts,
      String header,
      String content,
      String contentSha256,
      int tokenEstimate,
      List<String> roles,
      List<UUID> related,
      String searchA,
      String searchB,
      String searchC,
      String searchD) {}

  /** One file to chunk. {@code symbols} are this file's symbols. */
  record FileInput(
      String path, String language, String text, String parseStatus, List<SymbolFact> symbols) {}

  private Chunker() {}

  static List<Draft> chunk(FileInput file, Map<UUID, List<UUID>> related) {
    String[] lines = file.text().split("\\R", -1);
    String language = file.language() == null ? "text" : file.language();
    boolean parsed =
        (file.parseStatus().equals("PARSED") || file.parseStatus().equals("PARTIAL"))
            && !file.symbols().isEmpty();
    List<Draft> out = new ArrayList<>();
    if (parsed && language.equals("java")) {
      List<SymbolFact> top =
          file.symbols().stream()
              .filter(s -> TYPE_KINDS.contains(s.kind()) && s.parentId() == null)
              .toList();
      for (SymbolFact type : top) {
        typeChunks(file, lines, type, null, related, out);
      }
      if (out.isEmpty()) windows(file, lines, "WINDOW", out);
    } else if (parsed && (language.equals("javascript") || language.equals("typescript"))) {
      jsChunks(file, lines, related, out);
      if (out.isEmpty()) windows(file, lines, "WINDOW", out);
    } else if (language.equals("markdown")) {
      markdown(file, lines, out);
    } else if (CONFIG_LANGUAGES.contains(language) || isConfigName(file.path())) {
      if (tokens(file.text()) <= MAX_TOKENS) {
        out.add(
            draft(
                file,
                null,
                null,
                "CONFIG",
                1,
                lastContentLine(lines, 1, lines.length),
                1,
                1,
                file.text(),
                List.of(),
                List.of(),
                null,
                null));
      } else {
        windows(file, lines, "CONFIG", out);
      }
    } else {
      windows(file, lines, "WINDOW", out);
    }
    return out;
  }

  // ------------------------------------------------------------------ Java

  private static void typeChunks(
      FileInput file,
      String[] lines,
      SymbolFact type,
      @Nullable SymbolFact parent,
      Map<UUID, List<UUID>> related,
      List<Draft> out) {
    int start = withDoc(lines, type.startLine());
    String whole = slice(lines, start, type.endLine());
    List<SymbolFact> members =
        file.symbols().stream()
            .filter(s -> type.id().equals(s.parentId()) && !s.synthetic())
            .toList();
    if (tokens(whole) <= MAX_TOKENS) {
      out.add(
          draft(
              file,
              type,
              parent,
              "TYPE",
              start,
              type.endLine(),
              1,
              1,
              whole,
              type.roles(),
              related.getOrDefault(type.id(), List.of()),
              type.doc(),
              type.annotations()));
      // The whole type is one chunk: its members are symbols of this chunk too (weight A).
      Draft d = out.removeLast();
      StringBuilder names = new StringBuilder(d.searchA());
      for (SymbolFact m : file.symbols()) {
        if (m.startLine() >= type.startLine()
            && m.endLine() <= type.endLine()
            && !m.id().equals(type.id())
            && !m.synthetic()) {
          names.append(' ').append(m.name()).append(' ').append(IdentifierSplitter.split(m.name()));
        }
      }
      out.add(
          new Draft(
              d.symbolId(),
              d.parentSymbolId(),
              d.kind(),
              d.language(),
              d.startLine(),
              d.endLine(),
              d.part(),
              d.parts(),
              d.header(),
              d.content(),
              d.contentSha256(),
              d.tokenEstimate(),
              d.roles(),
              d.related(),
              names.toString().strip(),
              d.searchB(),
              d.searchC(),
              d.searchD()));
      return;
    }
    // Class header: declaration up to "{", fields and member signatures (no bodies).
    int declEnd = type.startLine();
    while (declEnd < type.endLine() && !lines[declEnd - 1].contains("{")) declEnd++;
    StringBuilder header = new StringBuilder(slice(lines, start, declEnd)).append('\n');
    for (SymbolFact m : members) {
      if (m.kind().equals("FIELD") || m.kind().equals("ENUM_CONSTANT")) {
        header.append(slice(lines, m.startLine(), m.endLine()).stripTrailing()).append('\n');
      } else if (CALLABLE_KINDS.contains(m.kind()) && m.signature() != null) {
        header.append("  ").append(m.signature()).append(";\n");
      } else if (TYPE_KINDS.contains(m.kind())) {
        header
            .append("  ")
            .append(
                m.signature() == null
                    ? m.kind().toLowerCase(Locale.ROOT) + " " + m.name()
                    : m.signature())
            .append(" { … }\n");
      }
    }
    header.append("}");
    out.add(
        draft(
            file,
            type,
            parent,
            "CLASS_HEADER",
            start,
            declEnd,
            1,
            1,
            header.toString(),
            type.roles(),
            related.getOrDefault(type.id(), List.of()),
            type.doc(),
            type.annotations()));
    for (SymbolFact m : members) {
      if (CALLABLE_KINDS.contains(m.kind())) {
        methodChunks(file, lines, m, type, related, out);
      } else if (TYPE_KINDS.contains(m.kind())) {
        typeChunks(file, lines, m, type, related, out);
      }
    }
  }

  private static void methodChunks(
      FileInput file,
      String[] lines,
      SymbolFact method,
      @Nullable SymbolFact owner,
      Map<UUID, List<UUID>> related,
      List<Draft> out) {
    int start = withDoc(lines, method.startLine());
    int end = Math.max(start, method.endLine());
    String text = slice(lines, start, end);
    List<String> roles = owner == null ? method.roles() : merge(owner.roles(), method.roles());
    String chunkKind =
        method.kind().equals("COMPONENT")
            ? "COMPONENT"
            : method.kind().equals("FUNCTION") ? "FUNCTION" : "METHOD";
    List<UUID> rel = related.getOrDefault(method.id(), List.of());
    if (tokens(text) <= MAX_TOKENS) {
      out.add(
          draft(
              file,
              method,
              owner,
              chunkKind,
              start,
              end,
              1,
              1,
              text,
              roles,
              rel,
              method.doc(),
              method.annotations()));
      return;
    }
    // Split at statement-like boundaries (lines ending a statement or block), ≤ 400 tokens, 3 lines
    // overlap.
    List<int[]> parts = new ArrayList<>();
    int partStart = start;
    int lastBoundary = -1;
    int tokensSoFar = 0;
    for (int line = start; line <= end; line++) {
      tokensSoFar += tokens(lines[line - 1]) + 1;
      String trimmed = lines[line - 1].strip();
      if (trimmed.isEmpty()
          || trimmed.endsWith(";")
          || trimmed.endsWith("{")
          || trimmed.endsWith("}")) lastBoundary = line;
      if (tokensSoFar > MAX_TOKENS && lastBoundary >= partStart) {
        int cut = lastBoundary;
        parts.add(new int[] {partStart, cut});
        partStart = Math.max(cut - PART_OVERLAP + 1, partStart + 1);
        tokensSoFar = tokens(slice(lines, partStart, line));
        lastBoundary = -1;
      }
    }
    parts.add(new int[] {partStart, end});
    for (int i = 0; i < parts.size(); i++) {
      int[] p = parts.get(i);
      out.add(
          draft(
              file,
              method,
              owner,
              chunkKind,
              p[0],
              p[1],
              i + 1,
              parts.size(),
              slice(lines, p[0], p[1]),
              roles,
              rel,
              method.doc(),
              method.annotations()));
    }
  }

  /**
   * JS/TS: top-level functions/components and types as units, classes like Java, and the remaining
   * top-level statements (imports, route registrations, `app.listen`) as MODULE_CODE chunks split
   * at blank lines (RAG_SPECIFICATION §3.1 rule 7).
   */
  private static void jsChunks(
      FileInput file, String[] lines, Map<UUID, List<UUID>> related, List<Draft> out) {
    SymbolFact module =
        file.symbols().stream()
            .filter(s -> s.kind().equals("MODULE") && s.parentId() == null)
            .findFirst()
            .orElse(null);
    if (module == null) return;
    boolean[] covered = new boolean[lines.length + 2];
    for (SymbolFact s : file.symbols()) {
      if (!module.id().equals(s.parentId()) || s.synthetic()) continue;
      if (TYPE_KINDS.contains(s.kind())) typeChunks(file, lines, s, null, related, out);
      else if (s.kind().equals("FUNCTION") || s.kind().equals("COMPONENT"))
        methodChunks(file, lines, s, null, related, out);
      else continue; // variables stay with the module code around them
      for (int l = withDoc(lines, s.startLine()); l <= Math.min(s.endLine(), lines.length); l++)
        covered[l] = true;
    }
    List<int[]> blocks = new ArrayList<>(); // uncovered, non-blank runs separated by blank lines
    int start = -1;
    for (int l = 1; l <= lines.length + 1; l++) {
      boolean content = l <= lines.length && !covered[l] && !lines[l - 1].isBlank();
      if (content && start < 0) start = l;
      if (!content && start > 0) {
        blocks.add(new int[] {start, l - 1});
        start = -1;
      }
    }
    int from = -1;
    int to = -1;
    for (int[] b : blocks) {
      boolean adjacent = from > 0 && noCoveredBetween(covered, to, b[0]);
      if (from > 0 && (!adjacent || tokens(slice(lines, from, b[1])) > MAX_TOKENS)) {
        moduleCode(file, lines, from, to, out);
        from = -1;
      }
      if (from < 0) from = b[0];
      to = b[1];
    }
    if (from > 0) moduleCode(file, lines, from, to, out);
  }

  private static boolean noCoveredBetween(boolean[] covered, int a, int b) {
    for (int l = a + 1; l < b; l++) if (covered[l]) return false;
    return true;
  }

  private static void moduleCode(
      FileInput file, String[] lines, int from, int to, List<Draft> out) {
    String text = slice(lines, from, to);
    if (tokens(text) > MAX_TOKENS) {
      windowRange(file, lines, "MODULE_CODE", from, to, null, out);
    } else {
      out.add(
          draft(
              file,
              null,
              null,
              "MODULE_CODE",
              from,
              to,
              1,
              1,
              text,
              List.of(),
              List.of(),
              null,
              null));
    }
  }

  /** Moves a start line up over a directly preceding Javadoc/comment block. */
  static int withDoc(String[] lines, int startLine) {
    int s = startLine;
    int i = startLine - 1; // 1-based line above
    if (i >= 1 && lines[i - 1].strip().endsWith("*/")) {
      while (i >= 1 && !lines[i - 1].strip().startsWith("/*")) i--;
      if (i >= 1) s = i;
    }
    return s;
  }

  // ------------------------------------------------------------------ Markdown / windows

  private static void markdown(FileInput file, String[] lines, List<Draft> out) {
    int sectionStart = 1;
    String title = null;
    for (int line = 1; line <= lines.length + 1; line++) {
      boolean heading = line <= lines.length && lines[line - 1].matches("^#{1,6}\\s.*");
      if ((heading && line > sectionStart) || line == lines.length + 1) {
        int end = lastContentLine(lines, sectionStart, line - 1);
        String text = slice(lines, sectionStart, end);
        if (!text.isBlank()) {
          if (tokens(text) <= MAX_TOKENS) {
            out.add(
                draft(
                    file,
                    null,
                    null,
                    "DOC",
                    sectionStart,
                    end,
                    1,
                    1,
                    text,
                    List.of(),
                    List.of(),
                    title,
                    null));
          } else {
            windowRange(file, lines, "DOC", sectionStart, end, title, out);
          }
        }
        sectionStart = line;
      }
      if (heading) title = lines[line - 1].replaceAll("^#+\\s*", "").strip();
    }
  }

  private static void windows(FileInput file, String[] lines, String kind, List<Draft> out) {
    int last = lines.length;
    while (last > 1 && lines[last - 1].isBlank()) last--;
    if (last >= 1 && !file.text().isBlank()) windowRange(file, lines, kind, 1, last, null, out);
  }

  /** 60-line windows, 10 lines overlap; a window ends at a blank line when one is near the end. */
  private static void windowRange(
      FileInput file,
      String[] lines,
      String kind,
      int from,
      int to,
      @Nullable String title,
      List<Draft> out) {
    List<int[]> ranges = new ArrayList<>();
    int start = from;
    while (start <= to) {
      int end = Math.min(to, start + WINDOW - 1);
      if (end < to) {
        for (int b = end; b > start + WINDOW / 2; b--) {
          if (lines[b - 1].isBlank()) {
            end = b;
            break;
          }
        }
      }
      ranges.add(new int[] {start, end});
      if (end >= to) break;
      start = Math.max(end - WINDOW_OVERLAP + 1, start + 1);
    }
    for (int i = 0; i < ranges.size(); i++) {
      int[] r = ranges.get(i);
      out.add(
          draft(
              file,
              null,
              null,
              kind,
              r[0],
              r[1],
              i + 1,
              ranges.size(),
              slice(lines, r[0], r[1]),
              List.of(),
              List.of(),
              title,
              null));
    }
  }

  // ------------------------------------------------------------------ draft

  private static Draft draft(
      FileInput file,
      @Nullable SymbolFact symbol,
      @Nullable SymbolFact parent,
      String kind,
      int start,
      int end,
      int part,
      int parts,
      String content,
      List<String> roles,
      List<UUID> related,
      @Nullable String doc,
      @Nullable List<String> annotations) {
    String body = content.length() > 15_000 ? content.substring(0, 15_000) : content;
    String header = header(file.path(), symbol, parent, kind, part, parts, annotations);
    String a =
        symbol == null
            ? ""
            : symbol.name()
                + " "
                + IdentifierSplitter.split(symbol.name())
                + (parent == null
                    ? ""
                    : " " + parent.name() + " " + IdentifierSplitter.split(parent.name()));
    String b =
        IdentifierSplitter.split(file.path())
            + " "
            + String.join(" ", roles).toLowerCase(Locale.ROOT)
            + (annotations == null
                ? ""
                : " "
                    + annotations.stream()
                        .map(n -> n.toLowerCase(Locale.ROOT))
                        .collect(Collectors.joining(" ")));
    String c = doc == null ? "" : doc;
    String d = IdentifierSplitter.split(body);
    return new Draft(
        symbol == null ? null : symbol.id(),
        parent == null ? null : parent.id(),
        kind,
        file.language() == null ? "text" : file.language(),
        Math.max(1, start),
        Math.max(Math.max(1, start), end),
        part,
        parts,
        header,
        body,
        sha256(header + "\n" + body),
        tokens(header + "\n" + body),
        List.copyOf(roles),
        related.size() > 10 ? related.subList(0, 10) : List.copyOf(related),
        a.strip(),
        b.strip(),
        c,
        d);
  }

  /**
   * e.g. {@code File: …/PetService.java · class PetService (@Service) · method addPet(…)
   * · @Transactional}.
   */
  private static String header(
      String path,
      @Nullable SymbolFact symbol,
      @Nullable SymbolFact parent,
      String kind,
      int part,
      int parts,
      @Nullable List<String> annotations) {
    StringBuilder h = new StringBuilder("File: ").append(path);
    SymbolFact type = symbol != null && TYPE_KINDS.contains(symbol.kind()) ? symbol : parent;
    if (type != null) {
      h.append(" · ")
          .append(type.kind().toLowerCase(Locale.ROOT).replace('_', ' '))
          .append(' ')
          .append(type.name());
      List<String> stereo =
          type.annotations().stream()
              .filter(n -> Character.isUpperCase(n.charAt(0)))
              .limit(3)
              .toList();
      if (!stereo.isEmpty())
        h.append(" (")
            .append(stereo.stream().map(n -> "@" + n).collect(Collectors.joining(" ")))
            .append(')');
    }
    if (symbol != null && CALLABLE_KINDS.contains(symbol.kind())) {
      h.append(" · ")
          .append(symbol.kind().toLowerCase(Locale.ROOT))
          .append(' ')
          .append(symbol.signature() == null ? symbol.name() : symbol.signature());
      if (annotations != null && !annotations.isEmpty()) {
        h.append(" · ")
            .append(
                annotations.stream().limit(4).map(n -> "@" + n).collect(Collectors.joining(" ")));
      }
    } else if (!kind.equals("TYPE") && !kind.equals("CLASS_HEADER")) {
      h.append(" · ").append(kind.toLowerCase(Locale.ROOT));
    }
    if (parts > 1) h.append(" · part ").append(part).append('/').append(parts);
    return h.length() <= 600 ? h.toString() : h.substring(0, 597) + "...";
  }

  /** The last non-blank line in [from, to] (at least {@code from}): ranges never end on padding. */
  static int lastContentLine(String[] lines, int from, int to) {
    int end = Math.min(to, lines.length);
    while (end > from && lines[end - 1].isBlank()) end--;
    return Math.max(from, end);
  }

  static int tokens(String text) {
    return (int) Math.ceil(text.length() / 3.5);
  }

  static String slice(String[] lines, int from, int to) {
    StringBuilder b = new StringBuilder();
    for (int i = Math.max(1, from); i <= Math.min(to, lines.length); i++) {
      if (b.length() > 0) b.append('\n');
      b.append(lines[i - 1]);
    }
    return b.toString();
  }

  private static boolean isConfigName(String path) {
    String name = path.substring(path.lastIndexOf('/') + 1).toLowerCase(Locale.ROOT);
    return name.equals("dockerfile")
        || name.startsWith("docker-compose")
        || name.endsWith(".gradle")
        || name.endsWith(".gradle.kts")
        || name.startsWith(".env.");
  }

  private static List<String> merge(List<String> a, List<String> b) {
    List<String> out = new ArrayList<>(a);
    b.stream().filter(x -> !out.contains(x)).forEach(out::add);
    return out;
  }

  static String sha256(String text) {
    try {
      return HexFormat.of()
          .formatHex(
              MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }
}
