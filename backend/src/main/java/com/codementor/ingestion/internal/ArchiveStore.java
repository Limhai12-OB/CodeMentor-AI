package com.codementor.ingestion.internal;

import com.codementor.shared.ApiException;
import com.codementor.shared.ErrorCode;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * Streams an archive to disk with a byte limit, a ZIP signature check on the first bytes, and a
 * SHA-256 computed on the way (REPOSITORY_PROCESSING.md §2.1). Never buffers the whole archive.
 */
final class ArchiveStore {

  record Stored(Path path, long bytes, String sha256) {}

  private ArchiveStore() {}

  static Stored store(InputStream in, Path target, long maxBytes) {
    MessageDigest sha;
    try {
      sha = MessageDigest.getInstance("SHA-256");
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
    long total = 0;
    byte[] buffer = new byte[64 * 1024];
    try (OutputStream out =
        new DigestOutputStream(Files.newOutputStream(target, StandardOpenOption.CREATE_NEW), sha)) {
      byte[] head = in.readNBytes(4);
      if (!isZipSignature(head)) {
        throw new ApiException(
            ErrorCode.ZIP_INVALID,
            "This file isn't a ZIP archive.",
            "Choose a .zip file of your project folder.");
      }
      out.write(head);
      total = head.length;
      int n;
      while ((n = in.read(buffer)) > 0) {
        total += n;
        if (total > maxBytes) {
          throw tooLarge(maxBytes);
        }
        out.write(buffer, 0, n);
      }
    } catch (IOException e) {
      throw new ApiException(
          ErrorCode.ZIP_INVALID, "The archive couldn't be received completely.", "Try again.");
    }
    return new Stored(target, total, HexFormat.of().formatHex(sha.digest()));
  }

  static boolean isZipSignature(byte[] head) {
    return head.length == 4
        && head[0] == 'P'
        && head[1] == 'K'
        && ((head[2] == 3 && head[3] == 4) || (head[2] == 5 && head[3] == 6));
  }

  static ApiException tooLarge(long maxBytes) {
    return new ApiException(
        ErrorCode.IMPORT_TOO_LARGE,
        "The archive is larger than " + (maxBytes >> 20) + " MB.",
        "Remove build output, dependencies (node_modules, target) and large assets, then try again.");
  }
}
