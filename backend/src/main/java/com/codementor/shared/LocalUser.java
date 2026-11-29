package com.codementor.shared;

import java.util.UUID;

/** The single seeded local user of the MVP (ADR-6, DATABASE_DESIGN.md §3.1). */
public final class LocalUser {

  /** Matches the row inserted by V001. */
  public static final UUID ID = UUID.fromString("00000000-0000-7000-8000-000000000001");

  private LocalUser() {}
}
