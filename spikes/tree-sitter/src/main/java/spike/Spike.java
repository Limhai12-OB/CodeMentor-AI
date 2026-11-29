package spike;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Supplier;
import org.treesitter.TSLanguage;
import org.treesitter.TSNode;
import org.treesitter.TSParser;
import org.treesitter.TSQuery;
import org.treesitter.TSQueryCapture;
import org.treesitter.TSQueryCursor;
import org.treesitter.TSQueryMatch;
import org.treesitter.TSTree;
import org.treesitter.TreeSitterJavascript;
import org.treesitter.TreeSitterTsx;
import org.treesitter.TreeSitterTypescript;

/**
 * P4-28 Tree-sitter spike (REPOSITORY_PROCESSING.md §6.3). Parses generated and hand-written
 * samples only; never touches imported repositories. Usage: {@code java -cp ... spike.Spike
 * [verify|throughput|soak|all] [queriesDir]}.
 */
public final class Spike {

  record Lang(String name, Supplier<TSLanguage> language, String queryFile) {}

  static final List<Lang> LANGS = List.of(
      new Lang("javascript", TreeSitterJavascript::new, "javascript.scm"),
      new Lang("typescript", TreeSitterTypescript::new, "typescript.scm"),
      new Lang("tsx", TreeSitterTsx::new, "tsx.scm"));

  static Path queries = Path.of("queries");

  public static void main(String[] args) throws Exception {
    String mode = args.length > 0 ? args[0] : "all";
    if (args.length > 1) queries = Path.of(args[1]);
    System.out.printf(Locale.ROOT, "platform: %s %s · Java %s · cores %d%n", System.getProperty("os.name"), System.getProperty("os.arch"),
        System.getProperty("java.version"), Runtime.getRuntime().availableProcessors());
    System.out.printf(Locale.ROOT, "tree-sitter ABI: runtime %d (min compatible %d)%n", TSParser.TREE_SITTER_LANGUAGE_VERSION,
        TSParser.TREE_SITTER_MIN_COMPATIBLE_LANGUAGE_VERSION);
    if (mode.equals("verify") || mode.equals("all")) verify();
    if (mode.equals("throughput") || mode.equals("all")) throughput();
    if (mode.equals("soak") || mode.equals("all")) soak(Integer.getInteger("soak.files", 10_000), true);
    if (mode.equals("soak-unclosed")) soak(Integer.getInteger("soak.files", 10_000), false);
    if (mode.equals("cancel") || mode.equals("all")) cancel();
  }

  // ------------------------------------------------------------------ 1. load, parse, queries

  static void verify() throws IOException {
    System.out.println("\n== verify: load + parse + queries");
    Map<String, String> samples = Samples.handWritten();
    for (Lang lang : LANGS) {
      TSLanguage language = lang.language().get();
      System.out.printf(Locale.ROOT, "%s: grammar ABI %d%n", lang.name(), language.abiVersion());
      String source = Files.readString(queries.resolve(lang.queryFile()));
      try (TSParser parser = new TSParser(); TSQuery query = new TSQuery(language, source)) {
        if (!parser.setLanguage(language)) throw new IllegalStateException(lang.name() + ": incompatible grammar ABI");
        System.out.printf(Locale.ROOT, "  query %s: %d patterns, %d captures — compiled%n", lang.queryFile(), query.getPatternCount(),
            query.getCaptureCount());
        for (Map.Entry<String, String> s : samples.entrySet()) {
          if (!s.getKey().startsWith(lang.name() + ":")) continue;
          try (TSTree tree = parser.parseString(null, s.getValue())) {
            TSNode root = tree.getRootNode();
            Map<String, List<String>> captures = run(query, root, s.getValue());
            System.out.printf(Locale.ROOT, "  %-28s hasError=%-5s %s%n", s.getKey(), root.hasError(), summarize(captures));
            if (root.hasError() && !s.getKey().contains("broken")) throw new IllegalStateException("parse error in " + s.getKey());
          }
        }
      }
    }
  }

  static Map<String, List<String>> run(TSQuery query, TSNode root, String text) {
    Map<String, List<String>> out = new TreeMap<>();
    byte[] bytes = text.getBytes(java.nio.charset.StandardCharsets.UTF_8);
    try (TSQueryCursor cursor = new TSQueryCursor()) {
      cursor.exec(query, root, text);
      TSQueryMatch match = new TSQueryMatch();
      while (cursor.nextMatch(match)) {
        for (TSQueryCapture c : match.getCaptures()) {
          String name = query.getCaptureNameForId(c.getIndex());
          if (name.startsWith("_")) continue;
          TSNode n = c.getNode();
          String value = new String(bytes, n.getStartByte(), n.getEndByte() - n.getStartByte(), java.nio.charset.StandardCharsets.UTF_8);
          out.computeIfAbsent(name, k -> new ArrayList<>()).add(value.length() > 40 ? value.substring(0, 37) + "..." : value);
        }
      }
    }
    return out;
  }

  static String summarize(Map<String, List<String>> captures) {
    StringBuilder b = new StringBuilder();
    captures.forEach((k, v) -> b.append(k).append('=').append(v.size() <= 3 ? v : v.subList(0, 3) + "+" + (v.size() - 3)).append(' '));
    return b.toString().strip();
  }

  // ------------------------------------------------------------------ 2. throughput

  static void throughput() throws Exception {
    System.out.println("\n== throughput (parse + all queries, typical files)");
    List<Samples.File> files = Samples.generated(3_000, 7);
    long bytes = files.stream().mapToLong(f -> f.text().length()).sum();
    System.out.printf(Locale.ROOT, "corpus: %d files, %.1f MB, avg %d lines%n", files.size(), bytes / 1e6,
        files.stream().mapToLong(f -> f.text().lines().count()).sum() / files.size());
    try (Worker w = new Worker()) {
      long errors = 0;
      for (Samples.File f : files) {
        try (TSTree t = w.parsers.get(f.language()).parseString(null, f.text())) {
          if (t.getRootNode().hasError()) errors++;
        }
      }
      System.out.printf(Locale.ROOT, "files with parse errors: %d of %d%n", errors, files.size());
    }
    warmup(files.subList(0, 300));
    for (int threads : new int[] {1, Math.max(1, Runtime.getRuntime().availableProcessors() / 2)}) {
      long start = System.nanoTime();
      long captures = parseAll(files, threads);
      double secs = (System.nanoTime() - start) / 1e9;
      System.out.printf(Locale.ROOT, "threads=%d: %.0f files/s (%.2f MB/s), %d captures, %.2f s%n", threads, files.size() / secs,
          bytes / 1e6 / secs, captures, secs);
    }
  }

  static void warmup(List<Samples.File> files) throws Exception {
    parseAll(files, 1);
  }

  /** One parser and compiled queries per thread (parsers aren't thread-safe). */
  static long parseAll(List<Samples.File> files, int threads) throws Exception {
    try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
      List<Future<Long>> parts = new ArrayList<>();
      for (int t = 0; t < threads; t++) {
        final int slice = t;
        parts.add(pool.submit(() -> {
          Worker w = new Worker();
          long n = 0;
          try {
            for (int i = slice; i < files.size(); i += threads) n += w.process(files.get(i), true);
          } finally {
            w.close();
          }
          return n;
        }));
      }
      long total = 0;
      for (Future<Long> f : parts) total += f.get();
      return total;
    }
  }

  /** Per-thread parsers and queries for the three languages. */
  static final class Worker implements AutoCloseable {
    final Map<String, TSParser> parsers = new LinkedHashMap<>();
    final Map<String, TSQuery> queriesByLang = new LinkedHashMap<>();

    Worker() throws IOException {
      for (Lang lang : LANGS) {
        TSLanguage language = lang.language().get();
        TSParser p = new TSParser();
        p.setLanguage(language);
        parsers.put(lang.name(), p);
        queriesByLang.put(lang.name(), new TSQuery(language, Files.readString(queries.resolve(lang.queryFile()))));
      }
    }

    long process(Samples.File f, boolean closeTree) {
      TSTree tree = parsers.get(f.language()).parseString(null, f.text());
      try {
        long n = 0;
        for (List<String> v : run(queriesByLang.get(f.language()), tree.getRootNode(), f.text()).values()) n += v.size();
        return n;
      } finally {
        if (closeTree) tree.close();
      }
    }

    @Override
    public void close() {
      parsers.values().forEach(TSParser::close);
      queriesByLang.values().forEach(TSQuery::close);
    }
  }

  // ------------------------------------------------------------------ 2b. timeout via progress callback

  /** A native parse can't be interrupted; the progress callback is the abort hook (per-file timeout). */
  static void cancel() {
    System.out.println("\n== cancel: parse a large file with a 20 ms deadline via the progress callback");
    StringBuilder big = new StringBuilder();
    for (Samples.File f : Samples.generated(2_000, 3)) if (f.language().equals("typescript")) big.append(f.text()).append('\n');
    byte[] bytes = big.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
    try (TSParser parser = new TSParser()) {
      parser.setLanguage(new TreeSitterTypescript());
      long t0 = System.nanoTime();
      try (TSTree full = parser.parseString(null, big.toString())) {
        System.out.printf(Locale.ROOT, "full parse of %.1f MB: %d ms%n", bytes.length / 1e6, (System.nanoTime() - t0) / 1_000_000);
      }
      long deadline = System.nanoTime() + 20_000_000L;
      long t1 = System.nanoTime();
      // The byte[] is the reader's scratch buffer; the reader copies source bytes into it (null crashes the JVM).
      byte[] buffer = new byte[64 * 1024];
      org.treesitter.TSReader reader = (buf, offset, point) -> {
        if (offset >= bytes.length) return 0;
        int n = Math.min(buf.length, bytes.length - offset);
        System.arraycopy(bytes, offset, buf, 0, n);
        return n;
      };
      TSTree cut = parser.parseWithOptions(buffer, null, reader, org.treesitter.TSInputEncoding.TSInputEncodingUTF8,
          state -> System.nanoTime() > deadline);
      System.out.printf(Locale.ROOT, "with deadline: returned %s after %d ms%n", cut == null ? "null (aborted)" : "a tree",
          (System.nanoTime() - t1) / 1_000_000);
      if (cut != null) cut.close();
      parser.reset();
      long t2 = System.nanoTime();
      try (TSTree again = parser.parseWithOptions(buffer, null, reader, org.treesitter.TSInputEncoding.TSInputEncodingUTF8, state -> false)) {
        System.out.printf(Locale.ROOT, "same parser afterwards, no deadline: %s, hasError=%s, %d ms%n", again == null ? "null" : "tree",
            again != null && again.getRootNode().hasError(), (System.nanoTime() - t2) / 1_000_000);
      }
    }
  }

  // ------------------------------------------------------------------ 3. memory soak

  static void soak(int count, boolean closeTrees) throws Exception {
    System.out.printf(Locale.ROOT, "%n== soak: %d files, trees %s%n", count, closeTrees ? "closed after use" : "NOT closed (left to the Cleaner)");
    List<Samples.File> files = Samples.generated(500, 11);
    try (Worker w = new Worker()) {
      long rssStart = 0;
      for (int i = 1; i <= count; i++) {
        w.process(files.get(i % files.size()), closeTrees);
        if (i == 2000) {
          System.gc();
          rssStart = rssKb();
        }
        if (i % 1000 == 0) {
          System.gc();
          long heap = ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed() / 1024;
          System.out.printf(Locale.ROOT, "  %6d files: RSS %6d KB · heap %6d KB%n", i, rssKb(), heap);
        }
      }
      System.gc();
      long growth = rssKb() - rssStart;
      System.out.printf(Locale.ROOT, "RSS growth after warm-up (2 000 → %d files): %+d KB%n", count, growth);
    }
  }

  /** Resident set size of this process via `ps` (spike tooling only). */
  static long rssKb() throws IOException, InterruptedException {
    Path status = Path.of("/proc/self/status"); // Linux containers may not ship `ps`
    if (Files.exists(status)) {
      for (String line : Files.readAllLines(status)) {
        if (line.startsWith("VmRSS:")) return Long.parseLong(line.replaceAll("[^0-9]", ""));
      }
    }
    Process p = new ProcessBuilder("ps", "-o", "rss=", "-p", String.valueOf(ProcessHandle.current().pid())).redirectErrorStream(true).start();
    String out = new String(p.getInputStream().readAllBytes()).strip();
    p.waitFor();
    return Long.parseLong(out);
  }
}
