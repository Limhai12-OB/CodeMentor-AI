package com.codementor.analysis.internal;

import com.codementor.analysis.ProjectAnalyzed;
import com.codementor.analysis.internal.Facts.AnalyzedFile;
import com.codementor.codeintel.Analyzers;
import com.codementor.codeintel.CodeModel.Diagnostic;
import com.codementor.codeintel.CodeModel.FileAnalysis;
import com.codementor.codeintel.CodeModel.SourceFile;
import com.codementor.codeintel.CodeModel.SymbolDecl;
import com.codementor.codeintel.LanguageAnalyzer;
import com.codementor.jobs.JobContext;
import com.codementor.jobs.JobStage;
import com.codementor.jobs.JobType;
import com.codementor.project.DiagnosticRecord;
import com.codementor.project.InventoryFile;
import com.codementor.project.ProjectStatus;
import com.codementor.project.Projects;
import com.codementor.security.SecretScanner;
import com.codementor.workspace.PathGuard;
import com.codementor.workspace.TextFiles;
import com.codementor.workspace.Workspace;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * The ANALYZING stage of {@code IMPORT_PIPELINE} (REPOSITORY_PROCESSING.md §4–5, §9): parse
 * analyzable files (cached by content), resolve across files, detect technologies, build the module
 * graph, persist everything in one transaction. A file that can't be parsed gets a diagnostic and
 * the job continues (FR-032). Cancellation keeps the import (project PARTIAL); a failure of the
 * stage itself removes the project like earlier stages (FR-018).
 */
@Component
class AnalysisStage implements JobStage {

  private static final Logger log = LoggerFactory.getLogger(AnalysisStage.class);
  static final Set<String> MANIFESTS =
      Set.of(
          "pom.xml",
          "build.gradle",
          "build.gradle.kts",
          "package.json",
          "tsconfig.json",
          "dockerfile",
          "docker-compose.yml",
          "docker-compose.yaml",
          "compose.yml",
          "compose.yaml");

  private final Projects projects;
  private final Analyzers analyzers;
  private final AnalysisRepository repository;
  private final PathGuard guard;
  private final Workspace workspace;
  private final JsonMapper json;
  private final ApplicationEventPublisher events;

  AnalysisStage(
      Projects projects,
      Analyzers analyzers,
      AnalysisRepository repository,
      PathGuard guard,
      Workspace workspace,
      JsonMapper json,
      ApplicationEventPublisher events) {
    this.projects = projects;
    this.analyzers = analyzers;
    this.repository = repository;
    this.guard = guard;
    this.workspace = workspace;
    this.json = json;
    this.events = events;
  }

  @Override
  public JobType jobType() {
    return JobType.IMPORT_PIPELINE;
  }

  @Override
  public Set<JobType> jobTypes() {
    return Set.of(JobType.IMPORT_PIPELINE, JobType.REANALYZE);
  }

  @Override
  public String name() {
    return "ANALYZING";
  }

  @Override
  public int order() {
    return 30;
  }

  @Override
  public void run(JobContext ctx) throws Exception {
    UUID projectId = ctx.projectId();
    projects.setStatus(projectId, ProjectStatus.ANALYZING);
    ctx.message("Analyzing source files…");
    List<InventoryFile> inventory = projects.inventory(projectId);
    List<InventoryFile> parseable =
        inventory.stream()
            .filter(f -> !f.binary() && !f.sensitive() && !f.ignored() && f.language() != null)
            .filter(f -> analyzers.forLanguage(f.language()).isPresent())
            .toList();
    ctx.counter("filesToAnalyze", parseable.size());
    // A FULL re-analysis ignores the content-addressed cache (API_CONTRACTS.md §4).
    boolean useCache = !"FULL".equals(ctx.params().get("mode"));

    // Parse in parallel (the analyzer pool bounds CPU); results come back in path order.
    List<AnalyzedFile> analyzed = new ArrayList<>();
    Map<UUID, String> parseStatus = new LinkedHashMap<>();
    List<DiagnosticRecord> diagnostics = new ArrayList<>();
    Set<String> versions = new LinkedHashSet<>();
    try (ExecutorService callers = Executors.newVirtualThreadPerTaskExecutor()) {
      List<Future<AnalyzedFile>> futures = new ArrayList<>();
      for (InventoryFile f : parseable) {
        futures.add(callers.submit(() -> analyzeFile(projectId, f, useCache)));
      }
      int done = 0;
      for (Future<AnalyzedFile> future : futures) {
        AnalyzedFile a = future.get();
        analyzed.add(a);
        parseStatus.put(a.fileId(), a.analysis().parseStatus());
        for (Diagnostic d : a.analysis().diagnostics()) {
          diagnostics.add(
              new DiagnosticRecord(
                  a.path(), "ANALYZING", d.severity(), d.code(), d.message(), d.line()));
        }
        if (++done % 50 == 0 || done == futures.size()) {
          ctx.throwIfCancelled();
          ctx.counter("filesAnalyzed", done);
          ctx.progress(0.8 * done / Math.max(futures.size(), 1));
        }
      }
    }
    for (InventoryFile f : parseable) {
      analyzers.forLanguage(f.language()).map(LanguageAnalyzer::version).ifPresent(versions::add);
    }
    ctx.throwIfCancelled();
    ctx.message("Resolving relationships…");

    List<AnalyzedFile> java = analyzed.stream().filter(a -> a.language().equals("java")).toList();
    Facts.Resolved resolved = new JavaResolver(java).resolve();

    TechnologyDetector.Result technologies =
        new TechnologyDetector(json)
            .detect(manifests(projectId, inventory), languageCounts(parseable));

    ModuleGraph.Graph graph = moduleGraph(java, inventory, resolved);
    ctx.throwIfCancelled();
    repository.replaceFacts(projectId, resolved, technologies, graph);
    String analysisVersion = String.join(",", versions);
    projects.setParseStatus(projectId, parseStatus, analysisVersion);
    projects.replaceStageDiagnostics(projectId, ctx.jobId(), "ANALYZING", diagnostics);
    projects.markAnalyzed(projectId, analysisVersion);
    ctx.counter("symbols", resolved.symbols().size());
    ctx.counter("relations", resolved.relations().size());
    long failed = parseStatus.values().stream().filter(s -> !s.equals("PARSED")).count();
    if (failed > 0) {
      ctx.warn(failed + " file(s) couldn't be fully parsed; they are still searchable by lines");
    }
    ctx.progress(1.0);
    events.publishEvent(new ProjectAnalyzed(projectId, ctx.jobId(), analysisVersion));
  }

  private AnalyzedFile analyzeFile(UUID projectId, InventoryFile f, boolean useCache) {
    String language = f.language();
    LanguageAnalyzer analyzer = analyzers.forLanguage(language).orElseThrow();
    Optional<FileAnalysis> cached =
        f.sha256() == null || !useCache
            ? Optional.empty()
            : repository.cached(f.sha256(), language, analyzer.version());
    FileAnalysis analysis;
    if (cached.isPresent()) {
      analysis = cached.get();
    } else {
      String text = readMasked(projectId, f);
      analysis =
          text == null
              ? FileAnalysis.failed(
                  "FAILED",
                  new Diagnostic("WARNING", "READ_FAILED", "The file couldn't be read", null))
              : analyzers.analyze(new SourceFile(f.path(), language, text));
      if (f.sha256() != null && !analysis.parseStatus().equals("TIMEOUT") && text != null) {
        repository.cache(f.sha256(), language, analyzer.version(), analysis);
      }
    }
    return new AnalyzedFile(f.id(), f.path(), language, f.role(), analysis);
  }

  /** Decoded with the inventory's encoding, secret values masked before parsing. */
  private String readMasked(UUID projectId, InventoryFile f) {
    try {
      byte[] bytes = Files.readAllBytes(guard.resolve(projectId, f.path()).path());
      return SecretScanner.applyMasks(TextFiles.decode(bytes, f.encoding()), f.maskedRanges());
    } catch (IOException | PathGuard.Denied e) {
      log.debug("Can't read {}: {}", f.path(), e.getMessage());
      return null;
    }
  }

  private List<TechnologyDetector.ManifestFile> manifests(
      UUID projectId, List<InventoryFile> inventory) {
    List<TechnologyDetector.ManifestFile> out = new ArrayList<>();
    for (InventoryFile f : inventory) {
      String name = f.path().substring(f.path().lastIndexOf('/') + 1).toLowerCase(Locale.ROOT);
      if (MANIFESTS.contains(name)
          && !f.binary()
          && !f.sensitive()
          && !"DEFAULT_RULE".equals(f.ignoreReason())
          && f.sizeBytes() <= 1024 * 1024) {
        String text = readMasked(projectId, f);
        if (text != null) out.add(new TechnologyDetector.ManifestFile(f.id(), f.path(), text));
      }
    }
    return out;
  }

  private static Map<String, Integer> languageCounts(List<InventoryFile> files) {
    Map<String, Integer> counts = new HashMap<>();
    files.forEach(f -> counts.merge(f.language(), 1, Integer::sum));
    return counts;
  }

  private static ModuleGraph.Graph moduleGraph(
      List<AnalyzedFile> java, List<InventoryFile> inventory, Facts.Resolved resolved) {
    Map<UUID, InventoryFile> byId = new HashMap<>();
    inventory.forEach(f -> byId.put(f.id(), f));
    List<ModuleGraph.FileInfo> infos = new ArrayList<>();
    for (AnalyzedFile a : java) {
      List<String> roles = new ArrayList<>();
      for (SymbolDecl s : a.analysis().symbols()) roles.addAll(s.roles());
      InventoryFile inv = byId.get(a.fileId());
      infos.add(
          new ModuleGraph.FileInfo(
              a.fileId(),
              packageOf(a),
              inv == null || inv.loc() == null ? 0 : inv.loc(),
              roles,
              "TEST".equals(a.role())));
    }
    Map<UUID, UUID> fileOfSymbol = new HashMap<>();
    resolved.symbols().forEach(s -> fileOfSymbol.put(s.id(), s.fileId()));
    List<UUID[]> refs = new ArrayList<>();
    for (Facts.RelationRow r : resolved.relations()) {
      if (r.toSymbolId() == null || r.kind().equals("ANNOTATED_WITH")) continue;
      UUID to = fileOfSymbol.get(r.toSymbolId());
      if (to != null && !to.equals(r.sourceFileId())) refs.add(new UUID[] {r.sourceFileId(), to});
    }
    return ModuleGraph.build(infos, refs, ModuleGraph.DEFAULT_DEPTH);
  }

  /** Declared package, or (if the file didn't parse) the package implied by its path. */
  static String packageOf(AnalyzedFile a) {
    String declared = a.analysis().fileFacts().get("package");
    if (declared != null) return declared;
    String path = a.path();
    for (String marker : List.of("src/main/java/", "src/test/java/", "java/")) {
      int i = path.indexOf(marker);
      if (i >= 0) {
        String rest = path.substring(i + marker.length());
        int slash = rest.lastIndexOf('/');
        return slash < 0 ? "" : rest.substring(0, slash).replace('/', '.');
      }
    }
    return "";
  }

  @Override
  public void aborted(JobContext ctx, Throwable cause, boolean cancelled) {
    if (ctx.type() == JobType.REANALYZE) {
      // Facts are replaced in one transaction, so the previous analysis is still intact.
      if (!cancelled) log.error("Re-analysis of project {} failed", ctx.projectId(), cause);
      if (projects.exists(ctx.projectId()))
        projects.setStatus(ctx.projectId(), ProjectStatus.READY);
      return;
    }
    if (cancelled) {
      // Extraction and scan succeeded: the files stay browsable, analysis can be re-run.
      if (projects.exists(ctx.projectId()))
        projects.setStatus(ctx.projectId(), ProjectStatus.PARTIAL);
    } else {
      log.error("Analysis of project {} failed", ctx.projectId(), cause);
      try {
        projects.delete(ctx.projectId());
      } catch (RuntimeException e) {
        log.warn("Cleanup after failed analysis: {}", e.getMessage());
      }
      workspace.delete(ctx.projectId());
    }
  }
}
