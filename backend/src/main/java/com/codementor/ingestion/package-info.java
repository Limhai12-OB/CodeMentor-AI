/**
 * Project import (REPOSITORY_PROCESSING.md §2, SECURITY_ARCHITECTURE.md §3, §5, §7): ZIP upload and
 * public GitHub archives, safe extraction, inventory and filtering, secret scanning, and the {@code
 * IMPORT_PIPELINE} job. Imported content is only ever read as data: nothing is executed, built,
 * installed or checked out.
 */
@ApplicationModule(
    displayName = "Ingestion",
    allowedDependencies = {"shared", "project", "workspace", "security", "jobs"})
package com.codementor.ingestion;

import org.springframework.modulith.ApplicationModule;
