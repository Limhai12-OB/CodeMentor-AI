package com.codementor.ingestion.internal;

import com.codementor.project.DiagnosticRecord;
import com.codementor.project.FileRecord;
import com.codementor.project.LanguageStat;
import com.codementor.security.ContentScan;
import com.codementor.security.MaskedRange;
import com.codementor.security.SecretScanner;
import com.codementor.workspace.TextFiles;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;
import org.eclipse.jgit.ignore.IgnoreNode;
import org.jspecify.annotations.Nullable;

/**
 * Inventory, filtering and security scan of an extracted project (REPOSITORY_PROCESSING.md
 * §2.4–2.5, §3). Reads files as bytes only; nothing is executed. Produces one {@link FileRecord}
 * per file and directory, diagnostics, and language statistics.
 */
class FileInventory {

  record Result(
      List<FileRecord> files,
      List<DiagnosticRecord> diagnostics,
      List<LanguageStat> languages,
      long totalBytes) {}

  /** Progress and cooperative cancellation hook. */
  interface Listener {
    void file(int done);
  }

  private final IngestionProperties properties;
  private final SecretScanner scanner;
  private final Set<String> ignoredDirs;
  private final List<Pattern> ignoredFiles;
  private final Set<String> lockfiles;
  private final Set<String> binaryExtensions;

  FileInventory(IngestionProperties properties, SecretScanner scanner) {
    this.properties = properties;
    this.scanner = scanner;
    IngestionProperties.Filter f = properties.filter();
    this.ignoredDirs = Set.copyOf(f.ignoredDirectories());
    this.ignoredFiles = f.ignoredFilePatterns().stream().map(FileInventory::glob).toList();
    this.lockfiles = Set.copyOf(f.lockfiles());
    this.binaryExtensions = Set.copyOf(f.binaryExtensions());
  }

  Result scan(Path root, List<String> focusPaths, Listener listener) throws IOException {
    IgnoreNode gitignore = loadGitignore(root);
    List<FileRecord> files = new ArrayList<>();
    List<DiagnosticRecord> diagnostics = new ArrayList<>();
    Map<String, long[]> dirStats = new TreeMap<>(); // path → {size, children}
    Map<String, int[]> languageStats = new HashMap<>(); // language → {files, loc}
    long[] total = {0};
    int[] done = {0};
    Files.walkFileTree(
        root,
        new SimpleFileVisitor<>() {
          @Override
          public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
            if (!dir.equals(root)) {
              String rel = relative(root, dir);
              dirStats.put(rel, new long[] {0, 0});
              countChild(dirStats, rel);
            }
            return FileVisitResult.CONTINUE;
          }

          @Override
          public FileVisitResult visitFile(Path file, BasicFileAttributes attrs)
              throws IOException {
            String rel = relative(root, file);
            countChild(dirStats, rel);
            if (!attrs.isRegularFile()) {
              // The extractor never creates links; anything else is reported and skipped.
              diagnostics.add(
                  new DiagnosticRecord(
                      null,
                      "SCANNING",
                      "WARNING",
                      "SPECIAL_FILE_SKIPPED",
                      "Skipped a link or special file: "
                          + com.codementor.workspace.PathRules.abbreviate(rel),
                      null));
              return FileVisitResult.CONTINUE;
            }
            FileRecord record =
                inspect(root, file, rel, attrs.size(), gitignore, focusPaths, diagnostics);
            files.add(record);
            total[0] += attrs.size();
            addSize(dirStats, rel, attrs.size());
            if (record.language() != null
                && LanguageDetector.CODE.contains(record.language())
                && record.ignoreReason() == null
                && record.sensitiveReason() == null) {
              int[] s = languageStats.computeIfAbsent(record.language(), k -> new int[2]);
              s[0]++;
              s[1] += record.loc() == null ? 0 : record.loc();
            }
            listener.file(++done[0]);
            return FileVisitResult.CONTINUE;
          }
        });
    // Directory rows: aggregate size, direct child count, and the ignore reason of a
    // default-ignored folder.
    for (Map.Entry<String, long[]> e : dirStats.entrySet()) {
      String dir = e.getKey();
      String ignore = dirIgnoreReason(dir, gitignore);
      files.add(
          new FileRecord(
              dir,
              FileRecord.Kind.DIR,
              null,
              null,
              null,
              e.getValue()[0],
              (int) e.getValue()[1],
              null,
              null,
              null,
              null,
              false,
              ignore,
              null,
              List.of()));
    }
    List<LanguageStat> languages =
        languageStats.entrySet().stream()
            .map(e -> new LanguageStat(e.getKey(), e.getValue()[0], e.getValue()[1]))
            .sorted((a, b) -> Integer.compare(b.loc(), a.loc()))
            .toList();
    return new Result(files, diagnostics, languages, total[0]);
  }

  private FileRecord inspect(
      Path root,
      Path file,
      String rel,
      long size,
      @Nullable IgnoreNode gitignore,
      List<String> focusPaths,
      List<DiagnosticRecord> diagnostics)
      throws IOException {
    String name = rel.substring(rel.lastIndexOf('/') + 1);
    String ext = LanguageDetector.extension(name);
    String sensitive = scanner.sensitiveByName(rel).orElse(null);
    String ignore = ignoreReason(rel, name, gitignore);
    boolean knownBinary = ext != null && binaryExtensions.contains(ext);

    if (size > properties.maxFileBytes()) {
      String language = LanguageDetector.language(name, null);
      return new FileRecord(
          rel,
          FileRecord.Kind.FILE,
          ext,
          language,
          LanguageDetector.role(rel, name, language),
          size,
          null,
          null,
          null,
          sha256(file),
          null,
          knownBinary,
          ignore != null ? ignore : "TOO_LARGE",
          sensitive,
          List.of());
    }
    byte[] bytes = Files.readAllBytes(file);
    String sha = HexFormat.of().formatHex(digest().digest(bytes));
    if (knownBinary || TextFiles.looksBinary(bytes)) {
      return new FileRecord(
          rel,
          FileRecord.Kind.FILE,
          ext,
          null,
          LanguageDetector.role(rel, name, null),
          size,
          null,
          null,
          null,
          sha,
          null,
          true,
          ignore != null ? ignore : "BINARY",
          sensitive,
          List.of());
    }
    String encoding = TextFiles.detectEncoding(bytes);
    if (!encoding.equals("UTF-8")) {
      diagnostics.add(
          new DiagnosticRecord(
              rel,
              "SCANNING",
              "INFO",
              "ENCODING_FALLBACK",
              "File isn't valid UTF-8; read as " + encoding + ".",
              null));
    }
    String text = TextFiles.decode(bytes, encoding);
    int lines = 0;
    int loc = 0;
    String firstLine = null;
    int start = 0;
    for (int i = 0; i <= text.length(); i++) {
      if (i == text.length() || text.charAt(i) == '\n') {
        String line = text.substring(start, i);
        if (firstLine == null) firstLine = line;
        if (i < text.length() || !line.isEmpty()) {
          lines++;
          if (!line.isBlank()) loc++;
        }
        start = i + 1;
      }
    }
    String language = LanguageDetector.language(name, firstLine);
    String role = LanguageDetector.role(rel, name, language);
    List<MaskedRange> masked = List.of();
    ContentScan scan = scanner.scan(text);
    if (scan.sensitive() && sensitive == null) {
      sensitive = scan.sensitiveReason();
    } else if (!scan.sensitive()) {
      masked = scan.maskedRanges();
    }
    if (ignore == null
        && !focusPaths.isEmpty()
        && LanguageDetector.CODE.contains(String.valueOf(language))
        && focusPaths.stream().noneMatch(f -> rel.equals(f) || rel.startsWith(f + "/"))) {
      ignore = "OUT_OF_FOCUS";
    }
    return new FileRecord(
        rel,
        FileRecord.Kind.FILE,
        ext,
        language,
        role,
        size,
        null,
        lines,
        loc,
        sha,
        encoding,
        false,
        ignore,
        sensitive,
        masked);
  }

  /** Default rules (folders, file patterns, lockfiles), then the root .gitignore. */
  @Nullable String ignoreReason(String rel, String name, @Nullable IgnoreNode gitignore) {
    String[] segments = rel.split("/");
    for (int i = 0; i < segments.length - 1; i++) {
      if (ignoredDirs.contains(segments[i])) {
        return "DEFAULT_RULE";
      }
    }
    String lower = name.toLowerCase(Locale.ROOT);
    if (lockfiles.contains(lower)
        || ignoredFiles.stream().anyMatch(p -> p.matcher(lower).matches())) {
      return "DEFAULT_RULE";
    }
    if (gitignore != null && isGitIgnored(gitignore, rel, false)) {
      return "GITIGNORE";
    }
    return null;
  }

  private @Nullable String dirIgnoreReason(String dir, @Nullable IgnoreNode gitignore) {
    for (String segment : dir.split("/")) {
      if (ignoredDirs.contains(segment)) {
        return "DEFAULT_RULE";
      }
    }
    return gitignore != null && isGitIgnored(gitignore, dir, true) ? "GITIGNORE" : null;
  }

  /**
   * A path is ignored if it, or any parent folder, matches (git semantics: files under an ignored
   * folder).
   */
  private static boolean isGitIgnored(IgnoreNode node, String rel, boolean dir) {
    String[] parts = rel.split("/");
    StringBuilder prefix = new StringBuilder();
    for (int i = 0; i < parts.length; i++) {
      if (i > 0) prefix.append('/');
      prefix.append(parts[i]);
      boolean isDir = dir || i < parts.length - 1;
      Boolean ignored = node.checkIgnored(prefix.toString(), isDir);
      if (Boolean.TRUE.equals(ignored)) {
        return true;
      }
    }
    return false;
  }

  private @Nullable IgnoreNode loadGitignore(Path root) throws IOException {
    if (!properties.filter().respectGitignore()) {
      return null;
    }
    Path file = root.resolve(".gitignore");
    if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) || Files.size(file) > 256 * 1024) {
      return null;
    }
    IgnoreNode node = new IgnoreNode();
    try (InputStream in = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
      node.parse(in); // parsing only: no git operations
    }
    return node;
  }

  private static void countChild(Map<String, long[]> dirs, String rel) {
    int slash = rel.lastIndexOf('/');
    if (slash > 0) {
      long[] parent = dirs.get(rel.substring(0, slash));
      if (parent != null) parent[1]++;
    }
  }

  private static void addSize(Map<String, long[]> dirs, String rel, long size) {
    for (int slash = rel.lastIndexOf('/'); slash > 0; slash = rel.lastIndexOf('/', slash - 1)) {
      long[] d = dirs.get(rel.substring(0, slash));
      if (d != null) d[0] += size;
    }
  }

  private static String relative(Path root, Path p) {
    return root.relativize(p).toString().replace('\\', '/');
  }

  private static String sha256(Path file) throws IOException {
    MessageDigest md = digest();
    try (InputStream in = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
      byte[] buf = new byte[64 * 1024];
      int n;
      while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
    }
    return HexFormat.of().formatHex(md.digest());
  }

  private static MessageDigest digest() {
    try {
      return MessageDigest.getInstance("SHA-256");
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }

  /** Simple glob for file names: {@code *} and {@code ?}. */
  static Pattern glob(String glob) {
    StringBuilder re = new StringBuilder();
    for (char c : glob.toLowerCase(Locale.ROOT).toCharArray()) {
      switch (c) {
        case '*' -> re.append(".*");
        case '?' -> re.append('.');
        default -> re.append(Pattern.quote(String.valueOf(c)));
      }
    }
    return Pattern.compile(re.toString());
  }
}
