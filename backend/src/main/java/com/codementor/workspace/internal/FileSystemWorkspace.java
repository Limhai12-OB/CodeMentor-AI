package com.codementor.workspace.internal;

import com.codementor.shared.CodeMentorProperties;
import com.codementor.workspace.Workspace;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
class FileSystemWorkspace implements Workspace {

  private static final Logger log = LoggerFactory.getLogger(FileSystemWorkspace.class);

  private final Path dataDir;
  private final Path projectsDir;
  private final boolean caseInsensitive;

  FileSystemWorkspace(CodeMentorProperties properties) {
    this.dataDir = properties.dataDir().toAbsolutePath().normalize();
    this.projectsDir = dataDir.resolve("projects");
    createPrivateDir(dataDir);
    createPrivateDir(projectsDir);
    this.caseInsensitive = probeCaseInsensitive(projectsDir);
  }

  @Override
  public Path dataDir() {
    return dataDir;
  }

  @Override
  public Path projectDir(UUID projectId) {
    return projectsDir.resolve(projectId.toString());
  }

  @Override
  public Path sourceDir(UUID projectId) {
    return projectDir(projectId).resolve("source");
  }

  @Override
  public Path tmpDir(UUID projectId) {
    return projectDir(projectId).resolve("tmp");
  }

  @Override
  public void create(UUID projectId) {
    Path dir = projectDir(projectId);
    try {
      Files.createDirectory(dir);
      setPrivate(dir);
      createPrivateDir(sourceDir(projectId));
      createPrivateDir(tmpDir(projectId));
    } catch (IOException e) {
      throw new UncheckedIOException("Can't create the project workspace", e);
    }
  }

  @Override
  public void delete(UUID projectId) {
    Path dir = projectDir(projectId);
    if (!Files.exists(dir, LinkOption.NOFOLLOW_LINKS)) {
      return;
    }
    try {
      // walkFileTree doesn't follow links by default: a link is deleted, never its target.
      Files.walkFileTree(
          dir,
          new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs)
                throws IOException {
              Files.deleteIfExists(file);
              return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path d, IOException exc) throws IOException {
              Files.deleteIfExists(d);
              return FileVisitResult.CONTINUE;
            }
          });
    } catch (NoSuchFileException ignored) {
      // already gone
    } catch (IOException e) {
      log.warn("Could not fully delete workspace {}: {}", projectId, e.getMessage());
    }
  }

  @Override
  public boolean exists(UUID projectId) {
    return Files.isDirectory(projectDir(projectId), LinkOption.NOFOLLOW_LINKS);
  }

  @Override
  public long diskUsage(UUID projectId) {
    AtomicLong total = new AtomicLong();
    try {
      Files.walkFileTree(
          projectDir(projectId),
          new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
              total.addAndGet(attrs.size());
              return FileVisitResult.CONTINUE;
            }
          });
    } catch (IOException e) {
      log.debug("Disk usage of {} incomplete: {}", projectId, e.getMessage());
    }
    return total.get();
  }

  @Override
  public boolean caseInsensitive() {
    return caseInsensitive;
  }

  private static void createPrivateDir(Path dir) {
    try {
      Files.createDirectories(dir);
      setPrivate(dir);
    } catch (IOException e) {
      throw new UncheckedIOException("Can't create " + dir, e);
    }
  }

  private static void setPrivate(Path dir) throws IOException {
    if (dir.getFileSystem().supportedFileAttributeViews().contains("posix")) {
      Files.setPosixFilePermissions(dir, PosixFilePermissions.fromString("rwx------"));
    }
  }

  private static boolean probeCaseInsensitive(Path dir) {
    try {
      Path probe = Files.createTempFile(dir, "case-probe-", ".tmp");
      try {
        Path upper = probe.resolveSibling(probe.getFileName().toString().toUpperCase());
        return Files.exists(upper);
      } finally {
        Files.deleteIfExists(probe);
      }
    } catch (IOException e) {
      return true; // be strict when unsure
    }
  }
}
