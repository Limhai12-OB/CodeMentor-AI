package com.codementor.workspace;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Confines file access to a project's {@code source/} directory (SECURITY_ARCHITECTURE.md §4).
 * Every check must pass: syntactic rules ({@link PathRules}), lexical confinement, real-path
 * confinement without following links, regular file or directory, and presence in the project
 * inventory. Files that weren't inventoried can't be read, even if they exist on disk.
 */
@Component
public class PathGuard {

  /** Thrown for any path that fails a check; the message is safe to show. */
  public static class Denied extends RuntimeException {
    private final String reason;

    Denied(String reason, String message) {
      super(message);
      this.reason = reason;
    }

    public String reason() {
      return reason;
    }
  }

  private final Workspace workspace;
  private final InventoryLookup inventory;

  public PathGuard(Workspace workspace, InventoryLookup inventory) {
    this.workspace = workspace;
    this.inventory = inventory;
  }

  /**
   * Lexical confinement. {@link PathRules#normalize} already rejects every escaping path; this is
   * the independent second check (defence in depth), tested directly.
   */
  static void requireWithin(Path root, Path candidate) {
    if (!candidate.startsWith(root) || candidate.equals(root)) {
      throw new Denied("OUTSIDE_ROOT", "Path is outside the project");
    }
  }

  public ResolvedPath resolve(UUID projectId, String relativePath) {
    String normalized;
    try {
      normalized = PathRules.normalize(relativePath);
    } catch (UnsafePathException e) {
      throw new Denied(e.reason(), e.getMessage());
    }
    Path root = workspace.sourceDir(projectId).toAbsolutePath().normalize();
    requireWithin(root, root.resolve(normalized).normalize());
    try {
      // Resolve the root once (the data dir itself may live under a link, e.g. /var on macOS),
      // then require that nothing below it is a link.
      Path realRoot = root.toRealPath();
      Path real = realRoot.resolve(normalized).normalize();
      requireWithin(realRoot, real);
      for (Path p = real; !p.equals(realRoot); p = p.getParent()) {
        if (Files.isSymbolicLink(p)) {
          throw new Denied("SYMLINK", "Links aren't followed");
        }
      }
      if (!Files.exists(real, LinkOption.NOFOLLOW_LINKS)) {
        throw new Denied("NOT_FOUND", "File not found");
      }
      boolean dir = Files.isDirectory(real, LinkOption.NOFOLLOW_LINKS);
      if (!dir && !Files.isRegularFile(real, LinkOption.NOFOLLOW_LINKS)) {
        throw new Denied("NOT_A_FILE", "Not a regular file or folder");
      }
      if (!inventory.isInventoried(projectId, normalized)) {
        throw new Denied("NOT_INVENTORIED", "File isn't part of the project inventory");
      }
      return new ResolvedPath(normalized, real, dir);
    } catch (NoSuchFileException e) {
      throw new Denied("NOT_FOUND", "File not found");
    } catch (IOException e) {
      throw new Denied("IO_ERROR", "File can't be read");
    }
  }
}
