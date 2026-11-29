package com.codementor.ingestion.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.codementor.project.FileRecord;
import com.codementor.security.SecretScanner;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Inventory & filtering, language/role detection, secret scan (REPOSITORY_PROCESSING.md §2.4–3;
 * P3-08, P3-09).
 */
class FileInventoryTest {

  @TempDir Path root;
  Map<String, FileRecord> files;
  FileInventory.Result result;

  static IngestionProperties properties() {
    return new IngestionProperties(
        200L << 20,
        1L << 30,
        50_000,
        100,
        1 << 20,
        1024,
        new IngestionProperties.Filter(
            List.of(".git", "node_modules", "target", "build", "dist"),
            List.of("*.min.js", "*.map"),
            List.of("package-lock.json", "yarn.lock"),
            List.of("png", "jar"),
            List.of("zip", "jar"),
            true),
        new IngestionProperties.Github(
            "https://api.github.com",
            List.of("codeload.github.com"),
            Duration.ofSeconds(5),
            Duration.ofSeconds(30),
            1 << 20));
  }

  private void write(String path, String content) throws IOException {
    Path p = root.resolve(path);
    Files.createDirectories(p.getParent());
    Files.writeString(p, content);
  }

  @BeforeEach
  void project() throws IOException {
    write(
        "src/main/java/com/acme/App.java",
        "package com.acme;\n\nclass App {\n  String k = \"AKIAIOSFODNN7EXAMPLE\";\n}\n");
    write("src/test/java/com/acme/AppTest.java", "class AppTest {}\n");
    write("web/src/Button.tsx", "export const Button = () => null;\n");
    write("web/src/Button.test.tsx", "test('x', () => {});\n");
    write("node_modules/react/index.js", "module.exports = {};\n");
    write("dist/app.min.js", "x\n");
    write("package-lock.json", "{}\n");
    write("package.json", "{\"name\":\"web\"}\n");
    write(".gitignore", "generated/\n*.log\n");
    write("generated/Model.java", "class Model {}\n");
    write("app.log", "log line\n");
    write(".env", "DB_PASSWORD=hunter2hunter2\n");
    write("deploy/id_rsa", "-----BEGIN RSA PRIVATE KEY-----\nabc\n-----END RSA PRIVATE KEY-----\n");
    write("README.md", "# Demo\n");
    write("big.sql", "x".repeat(2000));
    write("bin/run", "#!/usr/bin/env node\nconsole.log(1)\n");
    Files.write(root.resolve("logo.png"), new byte[] {(byte) 0x89, 'P', 'N', 'G', 0, 0});
    Files.write(root.resolve("data.bin"), new byte[] {1, 2, 0, 3});
    Files.write(root.resolve("latin1.txt"), new byte[] {'c', 'a', 'f', (byte) 0xE9, '\n'});
    result = new FileInventory(properties(), new SecretScanner()).scan(root, List.of(), d -> {});
    files =
        result.files().stream().collect(Collectors.toMap(FileRecord::path, Function.identity()));
  }

  @Test
  void languagesAndRolesFollowPathConventions() {
    assertThat(files.get("src/main/java/com/acme/App.java"))
        .extracting(FileRecord::language, FileRecord::role)
        .containsExactly("java", "SOURCE");
    assertThat(files.get("src/test/java/com/acme/AppTest.java").role()).isEqualTo("TEST");
    assertThat(files.get("web/src/Button.tsx"))
        .extracting(FileRecord::language, FileRecord::role)
        .containsExactly("typescript", "SOURCE");
    assertThat(files.get("web/src/Button.test.tsx").role()).isEqualTo("TEST");
    assertThat(files.get("package.json").role()).isEqualTo("BUILD");
    assertThat(files.get("README.md"))
        .extracting(FileRecord::language, FileRecord::role)
        .containsExactly("markdown", "DOCS");
    assertThat(files.get("bin/run").language()).isEqualTo("javascript"); // shebang
    assertThat(files.get("src/main/java/com/acme/App.java").loc()).isEqualTo(4);
    assertThat(result.languages()).extracting(l -> l.language()).contains("java", "typescript");
  }

  @Test
  void defaultRulesGitignoreSizeAndBinaryExclusions() {
    assertThat(files.get("node_modules/react/index.js").ignoreReason()).isEqualTo("DEFAULT_RULE");
    assertThat(files.get("node_modules").ignoreReason()).isEqualTo("DEFAULT_RULE");
    assertThat(files.get("dist/app.min.js").ignoreReason()).isEqualTo("DEFAULT_RULE");
    assertThat(files.get("package-lock.json").ignoreReason()).isEqualTo("DEFAULT_RULE");
    assertThat(files.get("generated/Model.java").ignoreReason()).isEqualTo("GITIGNORE");
    assertThat(files.get("app.log").ignoreReason()).isEqualTo("GITIGNORE");
    assertThat(files.get("big.sql").ignoreReason()).isEqualTo("TOO_LARGE");
    assertThat(files.get("logo.png"))
        .extracting(FileRecord::binary, FileRecord::ignoreReason)
        .containsExactly(true, "BINARY");
    assertThat(files.get("data.bin").binary()).isTrue();
    assertThat(files.get("src/main/java/com/acme/App.java").ignoreReason()).isNull();
  }

  @Test
  void sensitiveFilesAndMaskedValues() {
    assertThat(files.get(".env").sensitiveReason()).isEqualTo("FILENAME:.env");
    assertThat(files.get("deploy/id_rsa").sensitiveReason()).isEqualTo("FILENAME:id_rsa*");
    FileRecord app = files.get("src/main/java/com/acme/App.java");
    assertThat(app.sensitiveReason()).isNull();
    assertThat(app.maskedRanges())
        .singleElement()
        .satisfies(r -> {
          assertThat(r.line()).isEqualTo(4);
          assertThat(r.rule()).isEqualTo("AWS_ACCESS_KEY");
        });
  }

  @Test
  void encodingFallbackIsDiagnosedAndDirectoriesAggregate() {
    assertThat(files.get("latin1.txt").encoding()).isEqualTo("ISO-8859-1");
    assertThat(result.diagnostics())
        .anyMatch(d -> d.code().equals("ENCODING_FALLBACK") && "latin1.txt".equals(d.filePath()));
    FileRecord src = files.get("src");
    assertThat(src.kind()).isEqualTo(FileRecord.Kind.DIR);
    assertThat(src.childCount()).isEqualTo(2); // main, test
    assertThat(src.sizeBytes()).isGreaterThan(0);
  }

  @Test
  void focusPathsMarkOtherCodeOutOfFocus() throws IOException {
    var focused =
        new FileInventory(properties(), new SecretScanner()).scan(root, List.of("web"), d -> {});
    Map<String, FileRecord> byPath =
        focused.files().stream().collect(Collectors.toMap(FileRecord::path, Function.identity()));
    assertThat(byPath.get("src/main/java/com/acme/App.java").ignoreReason())
        .isEqualTo("OUT_OF_FOCUS");
    assertThat(byPath.get("web/src/Button.tsx").ignoreReason()).isNull();
  }
}
