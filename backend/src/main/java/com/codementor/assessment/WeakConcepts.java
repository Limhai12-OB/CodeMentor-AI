package com.codementor.assessment;

import java.util.List;
import java.util.UUID;

/**
 * Concepts the learner is weak in (mastery band NEEDS_REVIEW or DEVELOPING, FR-115), weakest first.
 * Provided by the progress module, which depends on assessment: dependency inversion keeps modules
 * acyclic.
 */
public interface WeakConcepts {

  List<String> weakConcepts(UUID projectId, UUID userId);
}
