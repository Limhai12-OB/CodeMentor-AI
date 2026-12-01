package com.codementor.project;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Public API of the project module, used by ingestion (and later analysis/indexing). */
public interface Projects {

  void create(NewProject project);

  boolean exists(UUID projectId);

  Optional<ProjectSummary> summary(UUID projectId);

  void setStatus(UUID projectId, ProjectStatus status);

  /** Records the SHA-256 of a downloaded GitHub archive (FR-020 duplicate detection). */
  void setArchiveSha256(UUID projectId, String sha256);

  /**
   * Replaces the inventory, diagnostics of the given stage, language stats and counters in one
   * transaction. Returns false if the project no longer exists (deleted meanwhile).
   */
  boolean saveInventory(
      UUID projectId,
      UUID jobId,
      String stage,
      List<FileRecord> files,
      List<DiagnosticRecord> diagnostics,
      List<LanguageStat> languages,
      long sizeBytes);

  /** Records extraction-stage diagnostics (archive-level, no file rows yet). */
  void addDiagnostics(UUID projectId, UUID jobId, List<DiagnosticRecord> diagnostics);

  /** Deletes all rows of the project (cascade) and publishes {@link ProjectDeleted}. */
  void delete(UUID projectId);

  /** All FILE rows of the inventory, ordered by path. */
  List<InventoryFile> inventory(UUID projectId);

  /** Sets parse status + analyzer version per file id (analysis stage). */
  void setParseStatus(
      UUID projectId, java.util.Map<UUID, String> statusByFile, String analyzerVersion);

  /** Replaces the diagnostics of one stage (file-level ones reference files by path). */
  void replaceStageDiagnostics(
      UUID projectId, UUID jobId, String stage, List<DiagnosticRecord> diagnostics);

  /** Records that analysis finished and recomputes counters. */
  void markAnalyzed(UUID projectId, String analysisVersion);

  /** Most recently opened first (never-opened ones by creation), at most {@code limit}. */
  List<ProjectSummary> recent(int limit);

  List<ProjectSummary> duplicatesByArchive(String archiveSha256);

  List<ProjectSummary> duplicatesByGithub(String sourceUrl, String commitSha);
}
