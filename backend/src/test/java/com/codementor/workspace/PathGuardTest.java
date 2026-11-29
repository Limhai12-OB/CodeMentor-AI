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

  @Test
  void pathRulesLimitsAndHelpers() {
    assertThatThrownBy(() -> PathRules.normalize(null)).isInstanceOf(UnsafePathException.class);
    String longPath = String.join("/", java.util.Collections.nCopies(5, "x".repeat(250)));
    assertThatThrownBy(() -> PathRules.normalize(longPath))
        .isInstanceOfSatisfying(
            UnsafePathException.class, e -> assertThat(e.reason()).isEqualTo("TOO_LONG"));
    assertThat(PathRules.parent("a/b/c.txt")).isEqualTo("a/b");
    assertThat(PathRules.parent("c.txt")).isEmpty();
    assertThat(PathRules.name("a/b/c.txt")).isEqualTo("c.txt");
    assertThat(PathRules.abbreviate("x".repeat(200))).hasSize(120).endsWith("...");
  }

  @Test
  void missingFilesAreNotFound() {
    inventory = Set.of("src/Gone.java");
    assertThatThrownBy(() -> guard.resolve(project, "src/Gone.java"))
        .isInstanceOfSatisfying(
            PathGuard.Denied.class, e -> assertThat(e.reason()).isEqualTo("NOT_FOUND"));
  }

  @Test
  void confinementCheckRejectsEscapesEvenIfNormalizationWereBypassed() {
    Path root = Path.of("/data/projects/p/source");
    assertThatThrownBy(
            () -> PathGuard.requireWithin(root, root.resolve("../../secret").normalize()))
        .isInstanceOfSatisfying(
            PathGuard.Denied.class, e -> assertThat(e.reason()).isEqualTo("OUTSIDE_ROOT"));
    assertThatThrownBy(() -> PathGuard.requireWithin(root, root))
        .isInstanceOf(PathGuard.Denied.class);
    PathGuard.requireWithin(root, root.resolve("src/A.java"));
  }

  @Test
  void specialFilesAreNotServed() throws IOException {
    // A Unix domain socket file: neither a regular file nor a directory (no process needed to
    // create
    // it). Socket paths are limited to ~104 bytes on macOS, so this test uses a short temp dir.
    Path shortData = Files.createTempDirectory(Path.of("/tmp"), "cmpg");
    UUID id = UUID.randomUUID();
    Path src = Files.createDirectories(shortData.resolve(id.toString().substring(0, 8)));
    Workspace ws =
        new Workspace() {
          public Path dataDir() {
            return shortData;
          }

          public Path projectDir(UUID p) {
            return src;
          }

          public Path sourceDir(UUID p) {
            return src;
          }

          public Path tmpDir(UUID p) {
            return src;
          }

          public void create(UUID p) {}

          public void delete(UUID p) {}

          public boolean exists(UUID p) {
            return true;
          }

          public long diskUsage(UUID p) {
            return 0;
          }

          public boolean caseInsensitive() {
            return false;
          }
        };
    PathGuard shortGuard = new PathGuard(ws, (p, path) -> true);
    Path socket = src.resolve("s.sock");
    try (var channel =
        java.nio.channels.ServerSocketChannel.open(java.net.StandardProtocolFamily.UNIX)) {
      channel.bind(java.net.UnixDomainSocketAddress.of(socket));
      assertThatThrownBy(() -> shortGuard.resolve(id, "s.sock"))
          .isInstanceOfSatisfying(
              PathGuard.Denied.class, e -> assertThat(e.reason()).isEqualTo("NOT_A_FILE"));
    } finally {
      Files.deleteIfExists(socket);
      Files.deleteIfExists(src);
      Files.deleteIfExists(shortData);
    }
  }
}
