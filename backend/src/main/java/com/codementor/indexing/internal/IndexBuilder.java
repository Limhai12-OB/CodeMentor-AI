package com.codementor.indexing.internal;

import com.codementor.analysis.CodeFacts;
import com.codementor.analysis.CodeFacts.SymbolFact;
import com.codementor.indexing.internal.Chunker.Draft;
import com.codementor.indexing.internal.IndexRepository.FileState;
import com.codementor.jobs.JobContext;
import com.codementor.project.InventoryFile;
import com.codementor.project.Projects;
import com.codementor.security.SecretScanner;
import com.codementor.workspace.PathGuard;
import com.codementor.workspace.TextFiles;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Builds the chunks of a new index version from the inventory and the analysis facts
 * (REPOSITORY_PROCESSING.md §7). Sensitive, ignored and binary files are never read or chunked.
 * Text is decoded and masked with the scan's ranges before chunking, so no stored or embedded text
 * contains a detected secret.
 */
@Component
class IndexBuilder {

  private static final Logger log = LoggerFactory.getLogger(IndexBuilder.class);
  static final long MAX_FILE_BYTES = 1_000_000;

  private final Projects projects;
  private final CodeFacts facts;
  private final IndexRepository repository;
  private final PathGuard guard;
  private final JdbcClient jdbc;

  IndexBuilder(
      Projects projects,
      CodeFacts facts,
      IndexRepository repository,
      PathGuard guard,
      JdbcClient jdbc) {
    this.projects = projects;
    this.facts = facts;
    this.repository = repository;
    this.guard = guard;
    this.jdbc = jdbc;
  }

  /** Chunks the project into a new BUILDING version and returns its id. */
  UUID build(JobContext ctx) {
    UUID projectId = ctx.projectId();
    List<InventoryFile> files =
        projects.inventory(projectId).stream()
            .filter(f -> !f.binary() && !f.sensitive() && !f.ignored())
            .toList();
    Map<UUID, List<SymbolFact>> symbolsByFile =
        facts.symbols(projectId).stream()
            .collect(
                Collectors.groupingBy(SymbolFact::fileId, LinkedHashMap::new, Collectors.toList()));
    Map<UUID, List<UUID>> related = facts.related(projectId);
    String analysisVersion =
        jdbc.sql("SELECT coalesce(analysis_version, '') FROM project WHERE id = :p")
            .param("p", projectId)
            .query(String.class)
            .single();
    UUID versionId = repository.createVersion(projectId, Chunker.VERSION, analysisVersion);
    ctx.counter("filesToIndex", files.size());

    Map<UUID, List<Draft>> byFile = new LinkedHashMap<>();
    List<FileState> states = new ArrayList<>();
    int done = 0;
    int chunks = 0;
    for (InventoryFile f : files) {
      if (done % 50 == 0) ctx.throwIfCancelled();
      String sha = f.sha256() == null ? "0".repeat(64) : f.sha256();
      String text = f.sizeBytes() > MAX_FILE_BYTES ? null : readMasked(projectId, f);
      if (text == null || text.isBlank()) {
        states.add(new FileState(f.id(), sha, "SKIPPED", 0));
      } else {
        try {
          List<Draft> drafts =
              Chunker.chunk(
                  new Chunker.FileInput(
                      f.path(),
                      f.language(),
                      text,
                      f.parseStatus() == null ? "NOT_PARSED" : f.parseStatus(),
                      symbolsByFile.getOrDefault(f.id(), List.of())),
                  related);
          byFile.put(f.id(), drafts);
          states.add(new FileState(f.id(), sha, "CHUNKED", drafts.size()));
          chunks += drafts.size();
        } catch (RuntimeException e) {
          log.warn("Chunking {} failed: {}", f.path(), e.toString());
          states.add(new FileState(f.id(), sha, "FAILED", 0));
        }
      }
      if (++done % 50 == 0 || done == files.size()) {
        ctx.counter("filesIndexed", done);
        ctx.progress(0.85 + 0.1 * done / Math.max(1, files.size()));
      }
    }
    ctx.throwIfCancelled();
    repository.insertChunks(projectId, versionId, byFile, states);
    ctx.counter("chunksTotal", chunks);
    return versionId;
  }

  private String readMasked(UUID projectId, InventoryFile f) {
    try {
      byte[] bytes = Files.readAllBytes(guard.resolve(projectId, f.path()).path());
      return SecretScanner.applyMasks(TextFiles.decode(bytes, f.encoding()), f.maskedRanges());
    } catch (IOException | PathGuard.Denied e) {
      log.debug("Can't read {}: {}", f.path(), e.getMessage());
      return null;
    }
  }
}
