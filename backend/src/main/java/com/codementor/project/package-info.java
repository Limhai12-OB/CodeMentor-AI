/**
 * Imported projects: metadata, file inventory, diagnostics, and the projects and files APIs
 * (DATABASE_DESIGN.md §4, API_CONTRACTS.md §3, §5). File content is only read through {@link
 * com.codementor.workspace.PathGuard}; sensitive files never return content and secret values are
 * masked (SECURITY_ARCHITECTURE.md §6.2).
 */
@ApplicationModule(
    displayName = "Project",
    allowedDependencies = {"shared", "workspace", "security"})
package com.codementor.project;

import org.springframework.modulith.ApplicationModule;
