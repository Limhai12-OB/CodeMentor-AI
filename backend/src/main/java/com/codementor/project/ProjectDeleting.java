package com.codementor.project;

import java.util.UUID;

/**
 * Published synchronously just before a project's rows are deleted, so modules can stop work for it
 * (e.g. cancel its running import) while the project still exists.
 */
public record ProjectDeleting(UUID projectId) {}
