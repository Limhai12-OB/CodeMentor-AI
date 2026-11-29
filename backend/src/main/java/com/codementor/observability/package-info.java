/**
 * Observability: correlation IDs, local error records, database/pgvector checks and the {@code
 * /system} endpoints (SYSTEM_ARCHITECTURE.md §7). Nothing leaves the machine.
 */
@ApplicationModule(displayName = "Observability", allowedDependencies = "shared")
package com.codementor.observability;

import org.springframework.modulith.ApplicationModule;
