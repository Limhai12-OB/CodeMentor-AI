package com.codementor.workspace;

import java.nio.file.Path;
import java.util.UUID;

/**
 * Data-directory layout (SECURITY_ARCHITECTURE.md §4): {@code {dataDir}/projects/{projectId}/} with
 * {@code source/} (extracted files, read-only after import) and {@code tmp/} (uploads). The project
 * id is a UUID, so no user-controlled text ever becomes a path segment here.
 */
public interface Workspace {

  Path dataDir();

  Path projectDir(UUID projectId);

  Path sourceDir(UUID projectId);

  Path tmpDir(UUID projectId);

  /** Creates the project directories ({@code 0700}); fails if they already exist. */
  void create(UUID projectId);

  /** Deletes the whole project directory, without following symbolic links. Idempotent. */
  void delete(UUID projectId);

  boolean exists(UUID projectId);

  /** Bytes used by the project directory. */
  long diskUsage(UUID projectId);

  /** Whether the data directory's file system treats {@code A} and {@code a} as the same name. */
  boolean caseInsensitive();
}
