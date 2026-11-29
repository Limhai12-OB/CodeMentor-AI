package com.codementor.jobs;

import java.util.UUID;

/** Minimal reference returned when a job is accepted (API_CONTRACTS.md §11.1). */
public record JobRef(UUID id, JobType type, JobStatus status) {}
