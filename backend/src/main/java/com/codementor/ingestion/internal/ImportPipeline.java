package com.codementor.ingestion.internal;

import com.codementor.ingestion.ProjectSourceReady;
import com.codementor.jobs.JobContext;
import com.codementor.jobs.JobHandler;
import com.codementor.jobs.JobType;
import com.codementor.project.DiagnosticRecord;
import com.codementor.project.ProjectStatus;
import com.codementor.project.Projects;
import com.codementor.security.SecretScanner;
import com.codementor.workspace.Workspace;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

/**
 * The {@code IMPORT_PIPELINE} job (REPOSITORY_PROCESSING.md §1, §9): EXTRACTING (download for
 * GitHub, then safe extraction) → SCANNING (inventory, filters, secrets). Until analysis exists
 * (Phase 4) a successful import ends in {@code READY}. Any failure or cancellation removes the
 * workspace and the project rows (FR-018); the job keeps the reason.
 */
@Component
class ImportPipeline implements JobHandler {

  private static final Logger log = LoggerFactory.getLogger(ImportPipeline.class);
  static final String UPLOAD = "upload.zip";

  private final Projects projects;
  private final Workspace workspace;
  private final IngestionProperties properties;
  private final GithubClient github;
  private final SafeZipExtractor extractor;
  private final FileInventory inventory;
  private final ApplicationEventPublisher events;

  ImportPipeline(
      Projects projects,
      Workspace workspace,
      IngestionProperties properties,
      GithubClient github,
      SecretScanner scanner,
      ApplicationEventPublisher events) {
    this.projects = projects;
    this.workspace = workspace;
    this.properties = properties;
    this.github = github;
    this.extractor = new SafeZipExtractor(properties.filter().archiveExtensions());
    this.inventory = new FileInventory(properties, scanner);
    this.events = events;
  }

  @Override
  public JobType type() {
    return JobType.IMPORT_PIPELINE;
  }

  @Override
  public void run(JobContext ctx) throws Exception {
    UUID projectId = ctx.projectId();
    try {
      runStages(ctx, projectId);
    } catch (Exception e) {
      cleanup(projectId);
      throw e;
    }
  }

  private void runStages(JobContext ctx, UUID projectId) throws Exception {
    if (!projects.exists(projectId)) {
      return; // deleted before it started
    }
    // ------------------------------------------------------------------ EXTRACTING
    ctx.stage("EXTRACTING");
    Path archive = workspace.tmpDir(projectId).resolve(UPLOAD);
    boolean fromGithub = "GITHUB".equals(ctx.params().get("source"));
    if (fromGithub) {
      ctx.message("Downloading from GitHub…");
      ArchiveStore.Stored stored =
          github.download(
              (String) ctx.params().get("owner"),
              (String) ctx.params().get("repo"),
              (String) ctx.params().get("commitSha"),
              archive);
      projects.setArchiveSha256(projectId, stored.sha256());
      ctx.counter("bytesDownloaded", stored.bytes());
    }
    ctx.throwIfCancelled();
    ctx.message("Extracting files safely…");
    SafeZipExtractor.Report report =
        extractor.extract(
            archive,
            workspace.sourceDir(projectId),
            new SafeZipExtractor.Limits(
                properties.maxUncompressedBytes(),
                properties.maxEntries(),
                properties.maxCompressionRatio(),
                properties.ratioCheckAfterBytes(),
                workspace.caseInsensitive()),
            fromGithub,
            (done, total, bytes) -> {
              if (done % 200 == 0 || done == total) {
                ctx.throwIfCancelled();
                ctx.counter("entriesDone", done);
                ctx.counter("entriesTotal", total);
                ctx.progress(0.5 * done / Math.max(total, 1));
              }
            });
    Files.deleteIfExists(archive);
    ctx.counter("filesExtracted", report.files());
    List<DiagnosticRecord> extraction = new ArrayList<>();
    for (SafeZipExtractor.Finding f : report.findings()) {
      extraction.add(
          new DiagnosticRecord(
              null,
              "EXTRACTING",
              f.severity(),
              f.code(),
              f.message() + " (" + f.path() + ")",
              null));
    }
    long skipped = report.findings().stream().filter(f -> f.code().endsWith("_SKIPPED")).count();
    if (skipped > 0) {
      ctx.warn(skipped + " link(s) or special file(s) were skipped");
    }

    // ------------------------------------------------------------------ SCANNING
    ctx.throwIfCancelled();
    ctx.stage("SCANNING");
    ctx.message("Listing files and checking for secrets…");
    @SuppressWarnings("unchecked")
    List<String> focus = (List<String>) ctx.params().getOrDefault("focusPaths", List.of());
    FileInventory.Result result =
        inventory.scan(
            workspace.sourceDir(projectId),
            focus,
            done -> {
              if (done % 200 == 0) {
                ctx.throwIfCancelled();
                ctx.counter("filesScanned", done);
                ctx.progress(0.5 + 0.5 * done / Math.max(report.files(), 1));
              }
            });
    ctx.throwIfCancelled();
    List<DiagnosticRecord> diagnostics = new ArrayList<>(result.diagnostics());
    if (!projects.saveInventory(
        projectId,
        ctx.jobId(),
        "SCANNING",
        result.files(),
        diagnostics,
        result.languages(),
        result.totalBytes())) {
      log.info("Project {} was deleted during import; stopping", projectId);
      return;
    }
    projects.addDiagnostics(projectId, ctx.jobId(), extraction);
    long sensitive = result.files().stream().filter(f -> f.sensitiveReason() != null).count();
    long ignored =
        result.files().stream()
            .filter(f ->
                f.ignoreReason() != null && f.kind() == com.codementor.project.FileRecord.Kind.FILE)
            .count();
    ctx.counter("filesTotal", report.files());
    ctx.counter("sensitiveFiles", sensitive);
    ctx.counter("ignoredFiles", ignored);
    if (sensitive > 0) {
      ctx.warn(sensitive + " sensitive file(s) detected: content hidden and excluded from AI");
    }
    ctx.progress(1.0);
    // Phase 3: no analysis stage yet, so the imported project is ready to browse.
    projects.setStatus(projectId, ProjectStatus.READY);
    ctx.message("Import complete");
    ctx.result("PROJECT", projectId);
    events.publishEvent(new ProjectSourceReady(projectId, ctx.jobId()));
  }

  /** FR-018: no partial files or rows remain after failure or cancellation. */
  private void cleanup(UUID projectId) {
    try {
      projects.delete(projectId); // workspace removed after commit (ProjectDeleted)
    } catch (RuntimeException e) {
      log.warn("Cleanup of project {} rows failed: {}", projectId, e.getMessage());
    }
    workspace.delete(projectId);
  }
}
