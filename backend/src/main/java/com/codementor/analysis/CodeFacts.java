package com.codementor.analysis;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Read access to analysis facts for later stages (indexing, grounding). */
public interface CodeFacts {

  /** A persisted symbol. */
  record SymbolFact(
      UUID id,
      UUID fileId,
      @Nullable UUID parentId,
      String kind,
      String name,
      String qualifiedName,
      @Nullable String signature,
      int startLine,
      int endLine,
      List<String> roles,
      List<String> annotations,
      @Nullable String doc,
      boolean synthetic) {}

  /** Summaries of these symbols of the project (unknown ids are left out), in the given order. */
  List<SymbolSummary> summaries(UUID projectId, List<UUID> symbolIds);

  /** All symbols of the project, ordered by file and start line. */
  List<SymbolFact> symbols(UUID projectId);

  /**
   * Up to 10 directly related symbols per symbol (EXACT/NAME_MATCH), by priority: callees, callers,
   * injected types, supertypes, mapped entities (RAG_SPECIFICATION.md §3.2).
   */
  Map<UUID, List<UUID>> related(UUID projectId);
}
