/**
 * Project workspaces on disk: the data-directory layout and {@link
 * com.codementor.workspace.PathGuard}, the only way to turn a user- or archive-supplied relative
 * path into a file system path (SECURITY_ARCHITECTURE.md §4).
 */
@ApplicationModule(displayName = "Workspace", allowedDependencies = "shared")
package com.codementor.workspace;

import org.springframework.modulith.ApplicationModule;
