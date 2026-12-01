/**
 * Learning progress (Phase 9): history of learning events, study sessions, mastery estimates and
 * recommendations (PRD FR-110–FR-118, DATABASE_DESIGN.md §8.7–8.10). Listens to {@link
 * com.codementor.shared.LearningActivity}; reads topics from learning and graded answers from
 * assessment.
 */
@ApplicationModule(
    displayName = "Progress",
    allowedDependencies = {
      "shared",
      "project",
      "ai",
      "learning",
      "lesson",
      "assessment",
      "explanation"
    })
package com.codementor.progress;

import org.springframework.modulith.ApplicationModule;
