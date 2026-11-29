package com.codementor.project;

import java.util.UUID;

/** Published when a project's rows were deleted; listeners clean up after commit. */
public record ProjectDeleted(UUID projectId) {}
