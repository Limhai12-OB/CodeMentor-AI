package com.codementor.project;

/** Lifecycle of a project (DATABASE_DESIGN.md §4.1). */
public enum ProjectStatus {
  IMPORTING,
  ANALYZING,
  INDEXING,
  READY,
  PARTIAL,
  FAILED
}
