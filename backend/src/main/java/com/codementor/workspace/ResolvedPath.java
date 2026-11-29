package com.codementor.workspace;

import java.nio.file.Path;

/** A path that passed every {@link PathGuard} check. */
public record ResolvedPath(String relativePath, Path path, boolean directory) {}
