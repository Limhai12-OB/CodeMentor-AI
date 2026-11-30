/**
 * Assessment (ASSESSMENT_ENGINE.md §2–5; FR-091–FR-102): quiz generation with semantic validation,
 * blind verification and deterministic code mutations; attempts with deterministic grading; rubric
 * grading of free-text answers with confidence; disputes. Topic progress follows a passed quiz.
 */
@ApplicationModule(
    displayName = "Assessment",
    allowedDependencies = {
      "shared",
      "project",
      "analysis",
      "codeintel",
      "indexing",
      "grounding",
      "ai",
      "learning",
      "jobs"
    })
package com.codementor.assessment;

import org.springframework.modulith.ApplicationModule;
