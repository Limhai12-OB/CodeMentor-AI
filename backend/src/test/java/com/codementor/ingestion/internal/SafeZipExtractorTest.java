package com.codementor.ingestion.internal;

import static com.codementor.support.ZipFixtures.zip;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.codementor.shared.ApiException;
import com.codementor.shared.ErrorCode;
import com.codementor.support.ZipFixtures;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Adversarial ZIP fixtures (SECURITY_ARCHITECTURE.md §3, P3-04; AC-IMP-02…05). Every fixture is
 * rejected with a specific code or handled as specified, and nothing is ever written outside the
 * extraction root.
 */
class SafeZipExtractorTest {

  @TempDir Path temp;
  Path root;
  Path outside;
  final SafeZipExtractor extractor = new SafeZipExtractor(List.of("zip", "jar", "tar", "gz"));
  static final SafeZipExtractor.Limits LIMITS =
      new SafeZipExtractor.Limits(10 * 1024 * 1024, 100, 100, 1024 * 1024, false);

  @BeforeEach
  void dirs() throws IOException {
    root = Files.createDirectories(temp.resolve("work/projects/p1/source"));
    outside = temp.resolve("work");
  }

  private SafeZipExtractor.Report extract(byte[] archive) throws IOException {
    return extract(archive, LIMITS, false);
  }

  private SafeZipExtractor.Report extract(
      byte[] archive, SafeZipExtractor.Limits limits, boolean strip) throws IOException {
    Path file = temp.resolve("upload-" + System.nanoTime() + ".zip");
    Files.write(file, archive);
    return extractor.extract(file, root, limits, strip, (d, t, b) -> {});
  }

  private void assertRejected(byte[] archive, ErrorCode code) throws IOException {
    assertThatThrownBy(() -> extract(archive))
        .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo(code));
    assertNothingOutsideRoot();
  }

  /** Only the root (and its parents) may exist below the work dir. */
  private void assertNothingOutsideRoot() throws IOException {
    try (Stream<Path> all = Files.walk(outside)) {
      assertThat(all.filter(p -> !p.startsWith(root) && !root.startsWith(p)).toList()).isEmpty();
    }
    assertThat(temp.resolve("evil.txt")).doesNotExist();
  }

  @Test
  void extractsANormalProjectWithSafePermissions() throws IOException {
    var report =
        extract(
            zip()
                .dir("src")
                .file("src/App.java", "class App {}")
                .file("README.md", "# hi")
                .bytes());
    assertThat(report.files()).isEqualTo(2);
    Path app = root.resolve("src/App.java");
    assertThat(Files.readString(app)).isEqualTo("class App {}");
    Set<PosixFilePermission> perms = Files.getPosixFilePermissions(app);
    assertThat(perms)
        .doesNotContain(
            PosixFilePermission.OWNER_EXECUTE,
            PosixFilePermission.GROUP_EXECUTE,
            PosixFilePermission.OTHERS_EXECUTE);
  }

  @ParameterizedTest(name = "unsafe path {0}")
  @ValueSource(
      strings = {
        "../evil.txt",
        "../../evil.txt",
        "a/../../evil.txt",
        "/etc/evil.txt",
        "C:/evil.txt",
        "C:\\evil.txt",
        "..\\..\\evil.txt",
        "a/b/../../../evil.txt",
        "a\u0000b.txt",
        "a/\u0007bell.txt"
      })
  void zipSlipAbsoluteAndControlNamesAreRejected(String name) throws IOException {
    assertRejected(
        zip().file("ok.txt", "x").stored(name, "pwned".getBytes(StandardCharsets.UTF_8)).bytes(),
        ErrorCode.ZIP_UNSAFE_PATH);
  }

  @Test
  void overlongAndTooDeepPathsAreRejected() throws IOException {
    assertRejected(zip().file("a".repeat(300) + ".txt", "x").bytes(), ErrorCode.ZIP_UNSAFE_PATH);
    assertRejected(zip().file("d/".repeat(70) + "f.txt", "x").bytes(), ErrorCode.ZIP_UNSAFE_PATH);
  }

  @Test
  void symlinksAreSkippedAndReportedNeverCreated() throws IOException {
    var report =
        extract(
            zip()
                .file("src/A.java", "class A {}")
                .symlink("link-to-passwd", "/etc/passwd")
                .symlink("src/up", "../../..")
                .bytes());
    assertThat(report.findings())
        .extracting(SafeZipExtractor.Finding::code)
        .containsOnly("SYMLINK_SKIPPED");
    assertThat(root.resolve("link-to-passwd")).doesNotExist();
    assertThat(Files.exists(root.resolve("src/up"), LinkOption.NOFOLLOW_LINKS)).isFalse();
    assertNothingOutsideRoot();
  }

  @Test
  void nestedArchivesAreStoredButNotOpened() throws IOException {
    byte[] inner = zip().file("../escape.txt", "x").bytes();
    var report = extract(zip().file("lib/inner.zip", inner).file("A.java", "class A {}").bytes());
    assertThat(root.resolve("lib/inner.zip")).exists();
    assertThat(report.findings())
        .extracting(SafeZipExtractor.Finding::code)
        .contains("NESTED_ARCHIVE");
    assertNothingOutsideRoot();
  }

  @Test
  void duplicateEntriesAreRejected() throws IOException {
    byte[] archive =
        zip().stored("A.java", "one".getBytes()).stored("A.java", "two".getBytes()).bytes();
    assertRejected(archive, ErrorCode.ZIP_UNSAFE_PATH);
    byte[] normalizedDuplicate =
        zip()
            .stored("src/A.java", "one".getBytes())
            .stored("src/./A.java", "two".getBytes())
            .bytes();
    assertRejected(normalizedDuplicate, ErrorCode.ZIP_UNSAFE_PATH);
  }

  @Test
  void caseOnlyDuplicatesAreRejectedOnCaseInsensitiveFileSystems() throws IOException {
    byte[] archive = zip().file("Readme.md", "a").file("README.md", "b").bytes();
    var insensitive =
        new SafeZipExtractor.Limits(LIMITS.maxUncompressedBytes(), 100, 100, 1 << 20, true);
    assertThatThrownBy(() -> extract(archive, insensitive, false))
        .isInstanceOfSatisfying(
            ApiException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.ZIP_UNSAFE_PATH));
  }

  @Test
  void zipBombIsStoppedByTheRatioRule() throws IOException {
    // 20 MB of zeros compresses ~1000:1
    assertRejected(zip().zeros("bomb.bin", 20 * 1024 * 1024).bytes(), ErrorCode.ZIP_BOMB_SUSPECTED);
  }

  @Test
  void totalUncompressedSizeIsCountedFromActualBytes() throws IOException {
    var small = new SafeZipExtractor.Limits(512 * 1024, 100, 10_000, 1 << 30, false);
    byte[] archive = zip().zeros("a.bin", 300 * 1024).zeros("b.bin", 300 * 1024).bytes();
    assertThatThrownBy(() -> extract(archive, small, false))
        .isInstanceOfSatisfying(
            ApiException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.ZIP_TOO_LARGE));
  }

  @Test
  void tooManyEntriesAreRejectedBeforeExtraction() throws IOException {
    ZipFixtures z = zip();
    for (int i = 0; i < 101; i++) {
      z.file("f" + i + ".txt", "x");
    }
    assertRejected(z.bytes(), ErrorCode.ZIP_TOO_MANY_ENTRIES);
    try (Stream<Path> files = Files.list(root)) {
      assertThat(files.toList()).isEmpty(); // nothing written: the count is checked first
    }
  }

  @Test
  void malformedArchivesAreInvalid() throws IOException {
    byte[] good = zip().file("A.java", "class A {}").bytes();
    assertRejected(ZipFixtures.truncated(good), ErrorCode.ZIP_INVALID);
    assertRejected("this is not a zip".getBytes(), ErrorCode.ZIP_INVALID);
    assertRejected(new byte[0], ErrorCode.ZIP_INVALID);
  }

  @Test
  void archiveWithOnlyDirectoriesIsEmpty() throws IOException {
    assertRejected(zip().dir("a").dir("a/b").bytes(), ErrorCode.ZIP_EMPTY);
  }

  @Test
  void fileAndFolderWithTheSameNameAreRejected() throws IOException {
    assertRejected(
        zip().file("src", "I am a file").file("src/A.java", "class A {}").bytes(),
        ErrorCode.ZIP_UNSAFE_PATH);
  }

  @Test
  void githubTopFolderIsStripped() throws IOException {
    var report =
        extract(
            zip()
                .dir("octo-repo-abc123/")
                .file("octo-repo-abc123/src/A.java", "class A {}")
                .bytes(),
            LIMITS,
            true);
    assertThat(report.files()).isEqualTo(1);
    assertThat(root.resolve("src/A.java")).exists();
    assertThat(root.resolve("octo-repo-abc123")).doesNotExist();
  }

  @Test
  void unicodeNamesAreNormalizedToNfc() throws IOException {
    extract(zip().file("cafe\u0301.txt", "x").bytes()); // decomposed é
    assertThat(root.resolve("caf\u00e9.txt")).exists();
  }

  @Test
  void cancellationFromTheListenerPassesThrough() throws IOException {
    Path file = temp.resolve("c.zip");
    Files.write(file, zip().file("a.txt", "x").file("b.txt", "y").bytes());
    assertThatThrownBy(() ->
            extractor.extract(
                file,
                root,
                LIMITS,
                false,
                (d, t, b) -> {
                  throw new IllegalStateException("cancelled");
                }))
        .isInstanceOf(IllegalStateException.class)
        .hasMessage("cancelled");
  }

  @Test
  void specialFilesAreSkippedAndRepeatedDirectoriesAndDotEntriesAreHarmless() throws IOException {
    var report =
        extract(
            zip()
                .dir("src")
                .dir("src")
                .dir("./")
                .mode("pipe", 010644, new byte[0])
                .mode("dev", 060644, new byte[0])
                .file("src/A.java", "class A {}")
                .bytes());
    assertThat(report.files()).isEqualTo(1);
    assertThat(report.findings())
        .extracting(SafeZipExtractor.Finding::code)
        .containsOnly("SPECIAL_FILE_SKIPPED");
    assertThat(root.resolve("pipe")).doesNotExist();
  }

  @Test
  void anExistingLinkInsideTheRootIsNeverTraversed() throws IOException {
    Path elsewhere = Files.createDirectories(temp.resolve("elsewhere"));
    Files.createSymbolicLink(root.resolve("link"), elsewhere);
    assertThatThrownBy(() -> extract(zip().file("link/evil.txt", "x").bytes()))
        .isInstanceOfSatisfying(
            ApiException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.ZIP_UNSAFE_PATH));
    assertThat(elsewhere.resolve("evil.txt")).doesNotExist();
  }

  @Test
  void existingFilesAreNeverOverwritten() throws IOException {
    Files.writeString(root.resolve("A.java"), "original");
    assertThatThrownBy(() -> extract(zip().file("A.java", "replaced").bytes()))
        .isInstanceOfSatisfying(
            ApiException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.ZIP_UNSAFE_PATH));
    assertThat(Files.readString(root.resolve("A.java"))).isEqualTo("original");
  }

  @Test
  void topFolderIsOnlyStrippedWhenEveryEntryShares() throws IOException {
    extract(zip().file("a/x.txt", "1").file("b/y.txt", "2").bytes(), LIMITS, true);
    assertThat(root.resolve("a/x.txt")).exists();
    assertThat(root.resolve("b/y.txt")).exists();
  }

  @Test
  void topFolderIsKeptWhenFilesSitAtTheRoot() throws IOException {
    extract(zip().file("README.md", "r").file("pkg/x.txt", "1").bytes(), LIMITS, true);
    assertThat(root.resolve("pkg/x.txt")).exists();
    assertThat(SafeZipExtractor.commonTopDirectory(List.of())).isNull();
  }
}
