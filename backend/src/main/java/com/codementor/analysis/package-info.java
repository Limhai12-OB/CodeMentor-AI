/**
 * Project analysis (REPOSITORY_PROCESSING.md §4–5): the ANALYZING stage, cross-file resolution with
 * confidence labels, technologies, entry points, routes, module graph, and the code-intelligence
 * API (API_CONTRACTS.md §6.1). Relationships are never invented: what can't be resolved from syntax
 * and the project's own symbol table is labelled AMBIGUOUS or UNRESOLVED.
 */
@ApplicationModule(
    displayName = "Analysis",
    allowedDependencies = {"shared", "project", "codeintel", "workspace", "security", "jobs"})
package com.codementor.analysis;

import org.springframework.modulith.ApplicationModule;
