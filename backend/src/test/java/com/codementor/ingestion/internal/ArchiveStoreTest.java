package com.codementor.ingestion.internal;

import static com.codementor.support.ZipFixtures.zip;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.codementor.shared.ApiException;
import com.codementor.shared.ErrorCode;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Streaming intake: signature, size limit while streaming, SHA-256 (REPOSITORY_PROCESSING.md §2.1;
 * P3-05).
 */
class ArchiveStoreTest {

  @TempDir Path temp;

  @Test
  void storesAndHashesAZip() throws Exception {
    byte[] archive = zip().file("A.java", "class A {}").bytes();
    var stored =
        ArchiveStore.store(new ByteArrayInputStream(archive), temp.resolve("a.zip"), 1 << 20);
    assertThat(stored.bytes()).isEqualTo(archive.length);
    assertThat(stored.sha256())
        .isEqualTo(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(archive)));
  }

  @Test
  void signatureIsCheckedNotTheExtension() {
    assertThatThrownBy(() ->
            ArchiveStore.store(
                new ByteArrayInputStream("MZ\u0090\u0000 not a zip".getBytes()),
                temp.resolve("b.zip"),
                1 << 20))
        .isInstanceOfSatisfying(
            ApiException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.ZIP_INVALID));
    assertThat(ArchiveStore.isZipSignature(new byte[] {'P', 'K', 5, 6})).isTrue(); // empty archive
    assertThat(ArchiveStore.isZipSignature(new byte[] {'P', 'K'})).isFalse();
  }

  @Test
  void sizeLimitIsEnforcedWhileStreaming() {
    byte[] archive =
        zip().file("big.bin", new byte[200_000]).stored("raw.bin", new byte[100_000]).bytes();
    assertThatThrownBy(() ->
            ArchiveStore.store(new ByteArrayInputStream(archive), temp.resolve("c.zip"), 50_000))
        .isInstanceOfSatisfying(
            ApiException.class,
            e -> {
              assertThat(e.code()).isEqualTo(ErrorCode.IMPORT_TOO_LARGE);
              assertThat(e.hint()).contains("node_modules");
            });
  }

  @Test
  void brokenUploadsAreReported() {
    InputStream failing =
        new InputStream() {
          int n;

          @Override
          public int read() throws IOException {
            if (n < 4) return new byte[] {'P', 'K', 3, 4}[n++];
            throw new IOException("connection reset");
          }
        };
    assertThatThrownBy(() -> ArchiveStore.store(failing, temp.resolve("d.zip"), 1 << 20))
        .isInstanceOfSatisfying(
            ApiException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.ZIP_INVALID));
  }
}
