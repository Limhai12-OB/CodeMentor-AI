package com.codementor.ingestion.internal;

import com.codementor.shared.ApiException;
import com.codementor.shared.ErrorCode;
import com.codementor.workspace.PathRules;
import com.codementor.workspace.UnsafePathException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry;
import org.apache.commons.compress.archivers.zip.ZipFile;

/**
 * Extracts an untrusted ZIP archive (SECURITY_ARCHITECTURE.md §3, REPOSITORY_PROCESSING.md §2.3).
 * Every entry is checked before any byte of it is written: normalised name, root confinement, links
 * and special files (skipped and reported), duplicates and case collisions, entry count, and actual
 * decompressed bytes (total and per-entry ratio). Nested archives are stored, never opened. Files
 * are created without execute bits. Any violation throws {@link ApiException} with a specific code;
 * the caller deletes the partial workspace.
 */
class SafeZipExtractor {

  /** Limits for one extraction. */
  record Limits(
      long maxUncompressedBytes,
      int maxEntries,
      int maxCompressionRatio,
      long ratioCheckAfterBytes,
      boolean caseInsensitive) {}

  /**
   * A non-fatal finding (skipped symlink, nested archive, …). Messages never contain file content.
   */
  record Finding(String code, String severity, String path, String message) {}

  record Report(int files, int directories, long bytesWritten, List<Finding> findings) {}

  /** Progress and cooperative cancellation hook. */
  interface Listener {
    void entry(int done, int total, long bytes);
  }

  private static final int UNIX_TYPE_MASK = 0170000;
  private static final int UNIX_REGULAR = 0100000;
  private static final int UNIX_DIRECTORY = 0040000;
  private static final int UNIX_SYMLINK = 0120000;

  private final Set<String> archiveExtensions;

  SafeZipExtractor(List<String> archiveExtensions) {
    this.archiveExtensions = Set.copyOf(archiveExtensions);
  }

  /**
   * @param stripTopDirectory remove a single top-level folder that wraps every entry (GitHub
   *     zipballs)
   */
  Report extract(
      Path archive, Path root, Limits limits, boolean stripTopDirectory, Listener listener) {
    Path target = root.toAbsolutePath().normalize();
    List<Finding> findings = new ArrayList<>();
    Set<String> seen = new HashSet<>();
    Set<String> seenCase = new HashSet<>();
    int files = 0;
    int dirs = 0;
    long total = 0;
    try (ZipFile zip = ZipFile.builder().setPath(archive).setUseUnicodeExtraFields(true).get()) {
      List<ZipArchiveEntry> entries = new ArrayList<>();
      for (Enumeration<ZipArchiveEntry> e = zip.getEntriesInPhysicalOrder();
          e.hasMoreElements(); ) {
        entries.add(e.nextElement());
        if (entries.size() > limits.maxEntries()) {
          throw new ApiException(
              ErrorCode.ZIP_TOO_MANY_ENTRIES,
              "The archive has more than " + String.format("%,d", limits.maxEntries()) + " files.",
              "Remove dependencies and build output (node_modules, target, build) and try again.");
        }
      }
      String prefix = stripTopDirectory ? commonTopDirectory(entries) : null;
      int done = 0;
      for (ZipArchiveEntry entry : entries) {
        done++;
        String raw = entry.getName();
        if (prefix != null) {
          raw = raw.substring(prefix.length());
          if (raw.isEmpty() || raw.equals("/")) {
            continue;
          }
        }
        String name;
        try {
          name = PathRules.normalize(raw);
        } catch (UnsafePathException ex) {
          if (ex.reason().equals("EMPTY")) {
            continue; // "./" or "/" entries carry nothing
          }
          throw unsafe(ex.getMessage());
        }
        Path out = target.resolve(name).normalize();
        if (!out.startsWith(target) || out.equals(target)) {
          throw unsafe("Path escapes the project folder: " + PathRules.abbreviate(raw));
        }
        int type = entry.getUnixMode() & UNIX_TYPE_MASK;
        if (entry.isUnixSymlink() || type == UNIX_SYMLINK) {
          findings.add(
              new Finding(
                  "SYMLINK_SKIPPED",
                  "WARNING",
                  name,
                  "Symbolic link skipped (links are never extracted)."));
          continue;
        }
        boolean dir = entry.isDirectory() || type == UNIX_DIRECTORY;
        if (!dir && type != 0 && type != UNIX_REGULAR) {
          findings.add(
              new Finding(
                  "SPECIAL_FILE_SKIPPED",
                  "WARNING",
                  name,
                  "Special file skipped (device, pipe or link)."));
          continue;
        }
        if (PathRules.hasWindowsReservedSegment(name) && isWindows()) {
          findings.add(
              new Finding(
                  "RESERVED_NAME_SKIPPED",
                  "WARNING",
                  name,
                  "Name not allowed on this system; skipped."));
          continue;
        }
        if (!seen.add(name)) {
          if (dir) {
            continue; // repeated directory entries are harmless
          }
          throw unsafe("The archive contains the same file twice: " + PathRules.abbreviate(name));
        }
        if (limits.caseInsensitive() && !seenCase.add(PathRules.caseKey(name)) && !dir) {
          throw unsafe(
              "Two files differ only in letter case, which this computer can't store separately: "
                  + PathRules.abbreviate(name));
        }
        if (dir) {
          createDirectories(target, out);
          dirs++;
          continue;
        }
        createDirectories(target, out.getParent());
        long written = copy(zip, entry, out, total, limits, name);
        total += written;
        files++;
        if (isArchive(name)) {
          findings.add(
              new Finding(
                  "NESTED_ARCHIVE",
                  "INFO",
                  name,
                  "Nested archive stored as a file; it isn't extracted."));
        }
        listener.entry(done, entries.size(), total);
      }
      if (files == 0) {
        throw new ApiException(
            ErrorCode.ZIP_EMPTY,
            "The archive contains no files.",
            "Choose the ZIP of a project folder.");
      }
      return new Report(files, dirs, total, List.copyOf(findings));
    } catch (IOException | IllegalArgumentException e) {
      // Malformed archive data. Cancellation and other runtime exceptions from the listener pass
      // through.
      throw new ApiException(
          ErrorCode.ZIP_INVALID,
          "The archive is damaged or isn't a ZIP file.",
          "Create the ZIP again (for example with Finder › Compress, or `zip -r`) and retry.");
    }
  }

  private long copy(
      ZipFile zip, ZipArchiveEntry entry, Path out, long totalSoFar, Limits limits, String name)
      throws IOException {
    if (!zip.canReadEntryData(entry)) {
      throw new ApiException(
          ErrorCode.ZIP_INVALID,
          "The archive uses encryption or a compression method that isn't supported: "
              + PathRules.abbreviate(name),
          "Create a standard, unencrypted ZIP and retry.");
    }
    long compressed = Math.max(entry.getCompressedSize(), 1);
    long written = 0;
    byte[] buffer = new byte[64 * 1024];
    try (InputStream in = zip.getInputStream(entry);
        OutputStream os =
            Files.newOutputStream(
                out,
                StandardOpenOption.CREATE_NEW,
                StandardOpenOption.WRITE,
                LinkOption.NOFOLLOW_LINKS)) {
      int n;
      while ((n = in.read(buffer)) > 0) {
        written += n;
        if (totalSoFar + written > limits.maxUncompressedBytes()) {
          throw new ApiException(
              ErrorCode.ZIP_TOO_LARGE,
              "The archive is larger than "
                  + gb(limits.maxUncompressedBytes())
                  + " when extracted.",
              "Remove build output, dependencies and large assets, then try again.");
        }
        if (written >= limits.ratioCheckAfterBytes()
            && written / compressed > limits.maxCompressionRatio()) {
          throw new ApiException(
              ErrorCode.ZIP_BOMB_SUSPECTED,
              "A file in the archive expands more than "
                  + limits.maxCompressionRatio()
                  + "× ("
                  + PathRules.abbreviate(name)
                  + "). This looks like a zip bomb.",
              "If this is a genuine project, remove the highly compressible file and retry.");
        }
        os.write(buffer, 0, n);
      }
    } catch (FileAlreadyExistsException e) {
      throw unsafe("The archive contains the same file twice: " + PathRules.abbreviate(name));
    }
    if (out.getFileSystem().supportedFileAttributeViews().contains("posix")) {
      Files.setPosixFilePermissions(out, PosixFilePermissions.fromString("rw-r--r--"));
    }
    return written;
  }

  private static void createDirectories(Path root, Path dir) throws IOException {
    if (dir.equals(root)) {
      return;
    }
    if (!dir.startsWith(root)) {
      throw unsafe("Path escapes the project folder");
    }
    // Walk down from the root so an existing link can never be traversed.
    Path current = root;
    for (Path part : root.relativize(dir)) {
      current = current.resolve(part);
      if (Files.isSymbolicLink(current)) {
        throw unsafe("Path goes through a link");
      }
      if (!Files.exists(current, LinkOption.NOFOLLOW_LINKS)) {
        Files.createDirectory(current);
        if (current.getFileSystem().supportedFileAttributeViews().contains("posix")) {
          Files.setPosixFilePermissions(current, PosixFilePermissions.fromString("rwxr-xr-x"));
        }
      } else if (!Files.isDirectory(current, LinkOption.NOFOLLOW_LINKS)) {
        throw unsafe(
            "A file and a folder have the same name: "
                + PathRules.abbreviate(root.relativize(current).toString()));
      }
    }
  }

  /** "owner-repo-sha/" when every entry starts with the same single folder, else null. */
  static String commonTopDirectory(List<ZipArchiveEntry> entries) {
    String prefix = null;
    for (ZipArchiveEntry e : entries) {
      String n = e.getName().replace('\\', '/');
      int slash = n.indexOf('/');
      if (slash <= 0) {
        return null;
      }
      String top = n.substring(0, slash + 1);
      if (top.equals("./") || top.equals("../")) {
        return null;
      }
      if (prefix == null) {
        prefix = top;
      } else if (!prefix.equals(top)) {
        return null;
      }
    }
    return prefix;
  }

  private boolean isArchive(String name) {
    String lower = name.toLowerCase(Locale.ROOT);
    return archiveExtensions.stream().anyMatch(ext -> lower.endsWith("." + ext));
  }

  private static boolean isWindows() {
    return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
  }

  private static ApiException unsafe(String detail) {
    return new ApiException(
        ErrorCode.ZIP_UNSAFE_PATH,
        detail,
        "The archive may have been crafted to write outside its folder. Use a ZIP you created yourself.");
  }

  private static String gb(long bytes) {
    return bytes >= 1L << 30 ? (bytes >> 30) + " GB" : (bytes >> 20) + " MB";
  }
}
