package com.codementor.analysis.internal;

import com.codementor.codeintel.CodeModel.FileAnalysis;
import com.codementor.codeintel.CodeModel.SymbolDecl;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Rows produced by analysis + resolution, ready to persist (DATABASE_DESIGN.md §4.5–4.11). */
final class Facts {

  private Facts() {}

  record AnalyzedFile(
      UUID fileId, String path, String language, @Nullable String role, FileAnalysis analysis) {}

  record SymbolRow(UUID id, UUID fileId, @Nullable UUID parentId, SymbolDecl decl) {}

  record RelationRow(
      UUID id,
      UUID fromSymbolId,
      String kind,
      String confidence,
      @Nullable UUID toSymbolId,
      @Nullable String toExternal,
      UUID sourceFileId,
      @Nullable Integer sourceLine,
      List<UUID> candidates) {}

  record FileDependencyRow(
      UUID fromFileId,
      @Nullable UUID toFileId,
      String specifier,
      String kind,
      String resolution,
      @Nullable String externalPackage,
      @Nullable Integer line) {}

  record RouteRow(
      String framework,
      @Nullable String httpMethod,
      String path,
      @Nullable UUID handlerSymbolId,
      UUID fileId,
      int line) {}

  record EntryPointRow(
      String kind, UUID fileId, @Nullable UUID symbolId, Map<String, Object> detail) {}

  record Resolved(
      List<SymbolRow> symbols,
      List<RelationRow> relations,
      List<FileDependencyRow> dependencies,
      List<RouteRow> routes,
      List<EntryPointRow> entryPoints) {}
}
