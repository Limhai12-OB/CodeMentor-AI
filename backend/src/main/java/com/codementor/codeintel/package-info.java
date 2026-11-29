/**
 * Language analyzers (REPOSITORY_PROCESSING.md §4): pure functions from file text to facts
 * (symbols, imports, references, routes, diagnostics). They parse but never compile or evaluate
 * code. Other modules use {@link com.codementor.codeintel.Analyzers}.
 */
@ApplicationModule(displayName = "Code intelligence", allowedDependencies = "shared")
package com.codementor.codeintel;

import org.springframework.modulith.ApplicationModule;
