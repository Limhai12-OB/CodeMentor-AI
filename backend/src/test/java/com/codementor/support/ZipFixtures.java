package com.codementor.support;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.zip.CRC32;
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry;
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream;

/**
 * Builds ZIP archives in tests, including adversarial ones (TESTING_STRATEGY.md §10): traversal
 * names, absolute paths, symlinks (unix mode in the central directory), duplicates, bombs.
 * Test-only.
 */
public final class ZipFixtures {

  private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
  private final ZipArchiveOutputStream zip = new ZipArchiveOutputStream(bytes);

  public static ZipFixtures zip() {
    return new ZipFixtures();
  }

  public ZipFixtures file(String name, String content) {
    return file(name, content.getBytes(StandardCharsets.UTF_8));
  }

  public ZipFixtures file(String name, byte[] content) {
    try {
      ZipArchiveEntry e = new ZipArchiveEntry(name);
      e.setUnixMode(0100644);
      zip.putArchiveEntry(e);
      zip.write(content);
      zip.closeArchiveEntry();
      return this;
    } catch (IOException ex) {
      throw new UncheckedIOException(ex);
    }
  }

  /** An entry stored uncompressed (lets tests write duplicate names that some writers reject). */
  public ZipFixtures stored(String name, byte[] content) {
    try {
      ZipArchiveEntry e = new ZipArchiveEntry(name);
      e.setMethod(ZipArchiveEntry.STORED);
      e.setSize(content.length);
      CRC32 crc = new CRC32();
      crc.update(content);
      e.setCrc(crc.getValue());
      zip.putArchiveEntry(e);
      zip.write(content);
      zip.closeArchiveEntry();
      return this;
    } catch (IOException ex) {
      throw new UncheckedIOException(ex);
    }
  }

  public ZipFixtures dir(String name) {
    try {
      ZipArchiveEntry e = new ZipArchiveEntry(name.endsWith("/") ? name : name + "/");
      e.setUnixMode(040755);
      zip.putArchiveEntry(e);
      zip.closeArchiveEntry();
      return this;
    } catch (IOException ex) {
      throw new UncheckedIOException(ex);
    }
  }

  /** An entry with an explicit unix mode (e.g. 010644 for a FIFO). */
  public ZipFixtures mode(String name, int unixMode, byte[] content) {
    try {
      ZipArchiveEntry e = new ZipArchiveEntry(name);
      e.setUnixMode(unixMode);
      zip.putArchiveEntry(e);
      zip.write(content);
      zip.closeArchiveEntry();
      return this;
    } catch (IOException ex) {
      throw new UncheckedIOException(ex);
    }
  }

  /** A symbolic link entry: unix mode 0120777, the target stored as content. */
  public ZipFixtures symlink(String name, String target) {
    try {
      ZipArchiveEntry e = new ZipArchiveEntry(name);
      e.setUnixMode(0120777);
      zip.putArchiveEntry(e);
      zip.write(target.getBytes(StandardCharsets.UTF_8));
      zip.closeArchiveEntry();
      return this;
    } catch (IOException ex) {
      throw new UncheckedIOException(ex);
    }
  }

  /** {@code size} zero bytes: compresses about 1000:1. */
  public ZipFixtures zeros(String name, int size) {
    return file(name, new byte[size]);
  }

  public byte[] bytes() {
    try {
      zip.finish();
      zip.close();
      return bytes.toByteArray();
    } catch (IOException ex) {
      throw new UncheckedIOException(ex);
    }
  }

  public Path write(Path target) {
    try {
      Files.write(target, bytes());
      return target;
    } catch (IOException ex) {
      throw new UncheckedIOException(ex);
    }
  }

  /** The archive cut in half (no central directory). */
  public static byte[] truncated(byte[] archive) {
    return Arrays.copyOf(archive, archive.length / 2);
  }
}
