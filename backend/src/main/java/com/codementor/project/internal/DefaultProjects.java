package com.codementor.project.internal;

import com.codementor.project.DiagnosticRecord;
import com.codementor.project.FileRecord;
import com.codementor.project.LanguageStat;
import com.codementor.project.NewProject;
import com.codementor.project.ProjectDeleted;
import com.codementor.project.ProjectDeleting;
import com.codementor.project.ProjectStatus;
import com.codementor.project.ProjectSummary;
import com.codementor.project.Projects;
import com.codementor.workspace.Workspace;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class DefaultProjects implements Projects {

  private final ProjectRepository repository;
  private final Workspace workspace;
  private final ApplicationEventPublisher events;

  DefaultProjects(
      ProjectRepository repository, Workspace workspace, ApplicationEventPublisher events) {
    this.repository = repository;
    this.workspace = workspace;
    this.events = events;
  }

  @Override
  public void create(NewProject project) {
    repository.insert(project);
  }

  @Override
  public boolean exists(UUID projectId) {
    return repository.exists(projectId);
  }

  @Override
  public Optional<ProjectSummary> summary(UUID projectId) {
    return repository.find(projectId).map(repository::summary);
  }

  @Override
  public void setArchiveSha256(UUID projectId, String sha256) {
    repository.setArchiveSha256(projectId, sha256);
  }

  @Override
  public void setStatus(UUID projectId, ProjectStatus status) {
    repository.setStatus(projectId, status);
  }

  @Override
  @Transactional
  public boolean saveInventory(
      UUID projectId,
      UUID jobId,
      String stage,
      List<FileRecord> files,
      List<DiagnosticRecord> diagnostics,
      List<LanguageStat> languages,
      long sizeBytes) {
    if (!repository.exists(projectId)) {
      return false;
    }
    repository.replaceInventory(projectId, files);
    repository.replaceDiagnostics(projectId, jobId, stage, diagnostics, true);
    repository.replaceLanguages(projectId, languages);
    repository.updateCounters(projectId, sizeBytes, workspace.diskUsage(projectId));
    return true;
  }

  @Override
  @Transactional
  public void addDiagnostics(UUID projectId, UUID jobId, List<DiagnosticRecord> diagnostics) {
    if (repository.exists(projectId) && !diagnostics.isEmpty()) {
      repository.replaceDiagnostics(
          projectId, jobId, diagnostics.getFirst().stage(), diagnostics, false);
    }
  }

  @Override
  @Transactional
  public void delete(UUID projectId) {
    events.publishEvent(new ProjectDeleting(projectId));
    repository.delete(projectId);
    events.publishEvent(new ProjectDeleted(projectId));
  }

  @Override
  public List<com.codementor.project.InventoryFile> inventory(UUID projectId) {
    return repository.inventory(projectId);
  }

  @Override
  @Transactional
  public void setParseStatus(
      UUID projectId, java.util.Map<UUID, String> statusByFile, String analyzerVersion) {
    repository.setParseStatus(statusByFile, analyzerVersion);
  }

  @Override
  @Transactional
  public void replaceStageDiagnostics(
      UUID projectId, UUID jobId, String stage, List<DiagnosticRecord> diagnostics) {
    repository.replaceDiagnostics(projectId, jobId, stage, diagnostics, true);
  }

  @Override
  @Transactional
  public void markAnalyzed(UUID projectId, String analysisVersion) {
    repository.markAnalyzed(projectId, analysisVersion, workspace.diskUsage(projectId));
  }

  @Override
  public List<ProjectSummary> recent(int limit) {
    return repository
        .list(null, "last_opened_at DESC NULLS LAST, created_at DESC", limit, 0)
        .stream()
        .map(repository::summary)
        .toList();
  }

  @Override
  public List<ProjectSummary> duplicatesByArchive(String archiveSha256) {
    return repository.byArchive(archiveSha256).stream().map(repository::summary).toList();
  }

  @Override
  public List<ProjectSummary> duplicatesByGithub(String sourceUrl, String commitSha) {
    return repository.byGithub(sourceUrl, commitSha).stream().map(repository::summary).toList();
  }
}
