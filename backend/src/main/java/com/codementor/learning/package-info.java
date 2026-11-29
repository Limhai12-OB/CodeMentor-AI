/**
 * Learning paths (LESSON_GENERATION.md §2–3; FR-051–FR-058, FR-061): learner profile, the concept
 * catalogue and deterministic concept candidates with anchors, structured path generation with
 * semantic validation and deterministic repair, modules/topics/anchors, and (until the progress
 * module exists) topic status.
 */
@ApplicationModule(
    displayName = "Learning",
    allowedDependencies = {"shared", "project", "analysis", "grounding", "ai", "jobs"})
package com.codementor.learning;

import org.springframework.modulith.ApplicationModule;
