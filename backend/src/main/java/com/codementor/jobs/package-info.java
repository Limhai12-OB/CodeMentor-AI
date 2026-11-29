/**
 * Background jobs: persistent registry, bounded execution, progress over SSE, cancellation, resume
 * and restart recovery (BACKEND_ARCHITECTURE.md §6). Feature modules contribute {@link
 * com.codementor.jobs.JobHandler} beans; the public API is {@link com.codementor.jobs.Jobs}.
 */
@ApplicationModule(displayName = "Jobs", allowedDependencies = "shared")
package com.codementor.jobs;

import org.springframework.modulith.ApplicationModule;
