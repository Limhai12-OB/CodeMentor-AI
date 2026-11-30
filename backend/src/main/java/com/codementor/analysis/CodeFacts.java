package com.codementor.analysis;

import java.util.List;
import java.util.Map;
import java.util.Optional;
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

  /**
   * A relation of one symbol, seen from that symbol: {@code OUT} for what it calls, injects,
   * extends…; {@code IN} for its callers and users. {@code other} is null for AMBIGUOUS or external
   * targets, which carry {@code external} instead.
   */
  record Relation(
      String kind,
      String direction,
      String confidence,
      @Nullable SymbolSummary other,
      @Nullable String external,
      @Nullable Integer line) {}

  /** A resolved import ({@code OUT}) or a file that imports this one ({@code IN}). */
  record FileLink(String direction, UUID fileId, String path) {}

  /** One symbol of the project, or empty. */
  Optional<SymbolFact> symbol(UUID projectId, UUID symbolId);

  /**
   * Relations of a symbol with confidence (EXACT, NAME_MATCH, AMBIGUOUS), most useful first:
   * callees, callers, injected types, supertypes, mapped entities, others; at most {@code limit}.
   */
  List<Relation> relations(UUID projectId, UUID symbolId, int limit);

  /** The symbols declared in a file, ordered by start line (its outline). */
  List<SymbolFact> fileSymbols(UUID projectId, UUID fileId);

  /** The innermost non-synthetic symbol whose range contains lines {@code start..end}, or empty. */
  Optional<SymbolFact> enclosing(UUID projectId, UUID fileId, int start, int end);

  /** Resolved imports of a file and the files importing it, at most {@code limit} each. */
  List<FileLink> fileLinks(UUID projectId, UUID fileId, int limit);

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
