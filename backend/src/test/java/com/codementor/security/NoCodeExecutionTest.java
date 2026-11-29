package com.codementor.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Static gate for "imported code is never executed" (SECURITY_ARCHITECTURE.md §7, NFR-020): no
 * production source may start processes or script engines. The only future exception is the bundled
 * parser fallback in {@code codeintel.internal.fallback} (Phase 4, if needed).
 */
class NoCodeExecutionTest {

  private static final List<String> FORBIDDEN =
      List.of(
          "ProcessBuilder",
          "Runtime.getRuntime().exec",
          ".exec(",
          "ScriptEngine",
          "javax.script",
          "jdk.jshell");

  @Test
  void productionCodeNeverStartsProcessesOrScriptEngines() throws IOException {
    Path main = Path.of("src/main/java");
    try (Stream<Path> files = Files.walk(main)) {
      List<String> offenders =
          files
              .filter(p -> p.toString().endsWith(".java"))
              .filter(
                  p -> !p.toString().replace('\\', '/').contains("codeintel/internal/fallback/"))
              .filter(p -> {
                try {
                  String src = Files.readString(p);
                  return FORBIDDEN.stream().anyMatch(src::contains);
                } catch (IOException e) {
                  throw new IllegalStateException(e);
                }
              })
              .map(p -> main.relativize(p).toString())
              .toList();
      assertThat(offenders).as("files using process/script execution").isEmpty();
    }
  }
}
