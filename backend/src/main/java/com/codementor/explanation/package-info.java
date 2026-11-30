/**
 * Code explanation (LESSON_GENERATION.md §5; FR-048, FR-075–FR-083): Deep Dive explanations for
 * files, symbols and ranges at a chosen depth, the explanation cache, the project tutor chat, the
 * Overview narrative and concept quick-explanations. Every displayed citation is validated by
 * {@code grounding}.
 */
@ApplicationModule(
    displayName = "Explanation",
    allowedDependencies = {"shared", "project", "analysis", "indexing", "grounding", "ai"})
package com.codementor.explanation;

import org.springframework.modulith.ApplicationModule;
