package com.codementor.project;

import java.util.UUID;

/** The running background job of a project, if any (shape of the jobs module's {@code JobRef}). */
public record ActiveJob(UUID id, String type, String status) {}
