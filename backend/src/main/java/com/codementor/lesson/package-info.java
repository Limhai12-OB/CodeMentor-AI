/**
 * Lessons (LESSON_GENERATION.md §4; FR-059, FR-060): streamed lesson generation for a topic from
 * its anchors with verbatim code excerpts, section parsing and validation, versions (the previous
 * lesson stays until a new one succeeds), references, prefetch of the next lesson, and lesson
 * lists.
 */
@ApplicationModule(
    displayName = "Lesson",
    allowedDependencies = {
      "shared",
      "project",
      "analysis",
      "indexing",
      "grounding",
      "ai",
      "learning",
      "jobs"
    })
package com.codementor.lesson;

import org.springframework.modulith.ApplicationModule;
