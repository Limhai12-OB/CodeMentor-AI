/**
 * Grounding (AI_ARCHITECTURE.md §8, §11; RAG_SPECIFICATION.md §8; PROMPT_DESIGN.md §2–3): builds
 * the untrusted parts of prompts safely — escaped tagged blocks, evidence with real line numbers
 * from masked text, token budgets with whole-block packing — and validates what models return
 * against the index (anchors, citations, excerpts), and runs streamed generations behind the SSE
 * protocol ({@link com.codementor.grounding.GenerationStreams}). Sensitive files fail closed: they
 * never become evidence.
 */
@ApplicationModule(
    displayName = "Grounding",
    allowedDependencies = {
      "shared",
      "project",
      "analysis",
      "indexing",
      "workspace",
      "security",
      "ai"
    })
package com.codementor.grounding;

import org.springframework.modulith.ApplicationModule;
