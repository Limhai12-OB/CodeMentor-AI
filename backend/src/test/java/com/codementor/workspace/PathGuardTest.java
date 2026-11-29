package com.codementor.workspace;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** PathGuard and PathRules (SECURITY_ARCHITECTURE.md §4, NFR-021; P3-02). */
class PathGuardTest {

  @TempDir Path data;
  UUID project = UUID.randomUUID();
  Path source;
  Set<String> inventory;
  PathGuard guard;

  @BeforeEach
  void setUp() throws IOException {
    source = Files.createDirectories(data.resolve("projects/" + project + "/source"));
    Files.createDirectories(source.resolve("src"));
    Files.writeString(source.resolve("src/A.java"), "class A {}");
    Files.writeString(source.resolve("not-inventoried.txt"), "x");
    Files.writeString(data.resolve("secret.txt"), "outside");
    inventory = Set.of("src", "src/A.java", "link", "src/link-dir");
    Workspace ws =
        new Workspace() {
          public Path dataDir() {
            return data;
          }

          public Path projectDir(UUID id) {
            return data.resolve("projects/" + id);
          }

          public Path sourceDir(UUID id) {
            return projectDir(id).resolve("source");
          }

          public Path tmpDir(UUID id) {
            return projectDir(id).resolve("tmp");
          }

          public void create(UUID id) {}

          public void delete(UUID id) {}

          public boolean exists(UUID id) {
            return true;
          }

          public long diskUsage(UUID id) {
            return 0;
          }

          public boolean caseInsensitive() {
            return false;
          }
        };
    guard = new PathGuard(ws, (p, path) -> p.equals(project) && inventory.contains(path));
  }

  @Test
  void resolvesInventoriedFilesAndFolders() {
    assertThat(guard.resolve(project, "src/A.java").directory()).isFalse();
    assertThat(guard.resolve(project, "./src/./A.java").relativePath()).isEqualTo("src/A.java");
    assertThat(guard.resolve(project, "src").directory()).isTrue();
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "../secret.txt",
        "../../secret.txt",
        "src/../../secret.txt",
        "/etc/passwd",
        "C:/Windows",
        "..",
        "src/..%2F..",
        "a\u0000b",
        "",
        "   "
      })
  void traversalAbsoluteAndMalformedPathsAreDenied(String path) {
    assertThatThrownBy(() -> guard.resolve(project, path)).isInstanceOf(PathGuard.Denied.class);
  }

  @Test
  void filesOutsideTheInventoryAreDeniedEvenIfTheyExist() {
    assertThatThrownBy(() -> guard.resolve(project, "not-inventoried.txt"))
        .isInstanceOfSatisfying(
            PathGuard.Denied.class, e -> assertThat(e.reason()).isEqualTo("NOT_INVENTORIED"));
  }

  @Test
  void anotherProjectsIdDoesNotGrantAccess() {
    assertThatThrownBy(() -> guard.resolve(UUID.randomUUID(), "src/A.java"))
        .isInstanceOf(PathGuard.Denied.class);
  }

  @Test
  void symlinksAreNeverFollowedEvenWhenInventoried() throws IOException {
    Files.createSymbolicLink(source.resolve("link"), data.resolve("secret.txt"));
    Files.createSymbolicLink(source.resolve("src/link-dir"), data);
    assertThatThrownBy(() -> guard.resolve(project, "link"))
        .isInstanceOfSatisfying(
            PathGuard.Denied.class,
            e -> assertThat(e.reason()).isIn("SYMLINK", "NOT_A_FILE", "OUTSIDE_ROOT"));
    assertThatThrownBy(() -> guard.resolve(project, "src/link-dir"))
        .isInstanceOf(PathGuard.Denied.class);
  }

  @Test
  void pathRulesNormalizeAndReject() {
    assertThat(PathRules.normalize("a\\b\\c.txt")).isEqualTo("a/b/c.txt");
    assertThat(PathRules.normalize("./a//b/")).isEqualTo("a/b");
    assertThat(PathRules.normalize("cafe\u0301")).isEqualTo("caf\u00e9");
    assertThatThrownBy(() -> PathRules.normalize("a/../b")).isInstanceOf(UnsafePathException.class);
    assertThatThrownBy(() -> PathRules.normalize("x".repeat(256)))
        .isInstanceOf(UnsafePathException.class);
    assertThat(PathRules.hasWindowsReservedSegment("src/CON.txt")).isTrue();
    assertThat(PathRules.hasWindowsReservedSegment("src/console.txt")).isFalse();
  }
}
