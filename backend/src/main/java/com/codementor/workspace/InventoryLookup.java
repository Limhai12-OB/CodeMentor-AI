package com.codementor.workspace;

import java.util.UUID;

/**
 * The database allow-list for {@link PathGuard} (SECURITY_ARCHITECTURE.md §4): only files recorded
 * in the project inventory may be read. Implemented by the {@code project} module.
 */
public interface InventoryLookup {

  boolean isInventoried(UUID projectId, String normalizedPath);
}
