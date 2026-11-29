package com.codementor.codeintel;

import com.codementor.codeintel.CodeModel.Diagnostic;
import com.codementor.codeintel.CodeModel.FileAnalysis;
import com.codementor.codeintel.CodeModel.SourceFile;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.stereotype.Component;

/**
 * Registry of analyzers with the per-file guards of REPOSITORY_PROCESSING.md §4.1: size cap,
 * timeout (5 s), and exception containment. A file that can't be analyzed yields an empty analysis
 * with a diagnostic, never an exception. Runs on a bounded pool (cores / 2).
 */
@Component
public class Analyzers implements DisposableBean {

  private static final Logger log = LoggerFactory.getLogger(Analyzers.class);
  public static final int MAX_FILE_CHARS = 1024 * 1024;
  public static final Duration TIMEOUT = Duration.ofSeconds(5);

  private final Map<String, LanguageAnalyzer> byLanguage = new HashMap<>();
  private final ExecutorService pool;

  public Analyzers(List<LanguageAnalyzer> analyzers) {
    for (LanguageAnalyzer a : analyzers) {
      for (String lang : a.languages()) {
        byLanguage.put(lang, a);
      }
    }
    int threads = Math.max(1, Runtime.getRuntime().availableProcessors() / 2);
    AtomicInteger n = new AtomicInteger();
    this.pool =
        Executors.newFixedThreadPool(
            threads,
            r -> {
              Thread t = new Thread(r, "analysis-" + n.incrementAndGet());
              t.setDaemon(true);
              return t;
            });
  }

  public Optional<LanguageAnalyzer> forLanguage(String language) {
    return Optional.ofNullable(byLanguage.get(language));
  }

  /** Analyzes one file with the guards; the result is cacheable (deterministic). */
  public FileAnalysis analyze(SourceFile file) {
    LanguageAnalyzer analyzer = byLanguage.get(file.language());
    if (analyzer == null) {
      return FileAnalysis.failed(
          "NOT_APPLICABLE",
          new Diagnostic("INFO", "NO_ANALYZER", "No analyzer for " + file.language(), null));
    }
    if (file.text().length() > MAX_FILE_CHARS) {
      return FileAnalysis.failed(
          "SKIPPED", new Diagnostic("WARNING", "FILE_TOO_LARGE", "File too large to parse", null));
    }
    Future<FileAnalysis> future = pool.submit(() -> analyzer.analyze(file));
    try {
      return future.get(TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);
    } catch (TimeoutException e) {
      future.cancel(true);
      return FileAnalysis.failed(
          "TIMEOUT",
          new Diagnostic(
              "WARNING",
              "PARSE_TIMEOUT",
              "Parsing took longer than 5 s; the file is searched by lines only",
              null));
    } catch (ExecutionException e) {
      log.warn("Analyzer failed on {}: {}", file.path(), e.getCause().toString());
      return FileAnalysis.failed(
          "FAILED",
          new Diagnostic(
              "WARNING",
              "PARSE_FAILED",
              "The file couldn't be analyzed; it is searched by lines only",
              null));
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      future.cancel(true);
      throw new IllegalStateException("Interrupted", e);
    }
  }

  @Override
  public void destroy() {
    pool.shutdownNow();
  }
}
