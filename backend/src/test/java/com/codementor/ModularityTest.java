package com.codementor;

import org.junit.jupiter.api.Test;
import org.springframework.modulith.core.ApplicationModules;

/** Enforces module boundaries and the acyclic dependency graph (BACKEND_ARCHITECTURE.md §2.1). */
class ModularityTest {

  @Test
  void moduleBoundariesAreRespected() {
    ApplicationModules.of(CodeMentorApplication.class).verify();
  }
}
