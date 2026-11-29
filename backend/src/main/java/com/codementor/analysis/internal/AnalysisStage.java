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
import java.util.HashSet;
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
    List<AnalyzedFile> jsts =
        analyzed.stream().filter(a -> JS_LANGUAGES.contains(a.language())).toList();
    List<TechnologyDetector.ManifestFile> manifests = manifests(projectId, inventory);
    TechnologyDetector.Result technologies =
        new TechnologyDetector(json).detect(manifests, languageCounts(parseable));

    Facts.Resolved javaFacts = new JavaResolver(java).resolve();
    Facts.Resolved jsFacts =
        jsts.isEmpty()
            ? new Facts.Resolved(List.of(), List.of(), List.of(), List.of(), List.of())
            : new JsResolver(jsts, filePaths(inventory), jsConfigs(projectId, inventory)).resolve();
    boolean next = technologies.technologies().stream().anyMatch(t -> t.name().equals("Next.js"));
    Facts.Resolved resolved = merge(javaFacts, jsFacts, next);

    ModuleGraph.Graph graph = moduleGraph(analyzed, inventory, resolved);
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

  static final Set<String> JS_LANGUAGES = Set.of("javascript", "typescript");

  /** Both languages' facts; Next.js file-system routes count only where Next.js is a dependency. */
  static Facts.Resolved merge(Facts.Resolved a, Facts.Resolved b, boolean next) {
    List<Facts.RouteRow> routes = new ArrayList<>(a.routes());
    b.routes().stream()
        .filter(r -> next || !r.framework().startsWith("NEXT_"))
        .forEach(routes::add);
    List<Facts.EntryPointRow> entries = new ArrayList<>(a.entryPoints());
    b.entryPoints().stream()
        .filter(e -> next || !e.kind().equals("NEXT_ROUTE"))
        .forEach(entries::add);
    return new Facts.Resolved(
        concat(a.symbols(), b.symbols()),
        concat(a.relations(), b.relations()),
        concat(a.dependencies(), b.dependencies()),
        routes,
        entries);
  }

  private static <T> List<T> concat(List<T> a, List<T> b) {
    List<T> out = new ArrayList<>(a);
    out.addAll(b);
    return out;
  }

  /** Every non-sensitive inventory path → id (imports may target files that aren't analyzed). */
  private static Map<String, UUID> filePaths(List<InventoryFile> inventory) {
    Map<String, UUID> out = new HashMap<>();
    for (InventoryFile f : inventory) if (!f.sensitive()) out.put(f.path(), f.id());
    return out;
  }

  /** tsconfig/jsconfig, package.json and pnpm-workspace.yaml texts for JS/TS resolution. */
  private Map<String, String> jsConfigs(UUID projectId, List<InventoryFile> inventory) {
    Map<String, String> out = new HashMap<>();
    for (InventoryFile f : inventory) {
      String name = f.path().substring(f.path().lastIndexOf('/') + 1).toLowerCase(Locale.ROOT);
      boolean config =
          name.equals("package.json")
              || name.equals("jsconfig.json")
              || name.equals("pnpm-workspace.yaml")
              || (name.startsWith("tsconfig") && name.endsWith(".json"));
      if (!config || f.binary() || f.sensitive() || f.ignored() || f.sizeBytes() > 1024 * 1024)
        continue;
      String text = readMasked(projectId, f);
      if (text != null) out.put(f.path(), text);
    }
    return out;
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
      List<AnalyzedFile> analyzedFiles, List<InventoryFile> inventory, Facts.Resolved resolved) {
    String wrapper = wrapperFolder(analyzedFiles);
    Map<UUID, InventoryFile> byId = new HashMap<>();
    inventory.forEach(f -> byId.put(f.id(), f));
    List<ModuleGraph.FileInfo> infos = new ArrayList<>();
    for (AnalyzedFile a : analyzedFiles) {
      List<String> roles = new ArrayList<>();
      for (SymbolDecl s : a.analysis().symbols()) roles.addAll(s.roles());
      InventoryFile inv = byId.get(a.fileId());
      boolean java = a.language().equals("java");
      infos.add(
          new ModuleGraph.FileInfo(
              a.fileId(),
              java ? packageOf(a) : "",
              inv == null || inv.loc() == null ? 0 : inv.loc(),
              roles,
              "TEST".equals(a.role()),
              java ? null : jsModuleKey(a.path(), wrapper)));
    }
    Map<UUID, UUID> fileOfSymbol = new HashMap<>();
    resolved.symbols().forEach(s -> fileOfSymbol.put(s.id(), s.fileId()));
    List<UUID[]> refs = new ArrayList<>();
    for (Facts.RelationRow r : resolved.relations()) {
      if (r.toSymbolId() == null || r.kind().equals("ANNOTATED_WITH")) continue;
      UUID to = fileOfSymbol.get(r.toSymbolId());
      if (to != null && !to.equals(r.sourceFileId())) refs.add(new UUID[] {r.sourceFileId(), to});
    }
    // For JS/TS the imports are the structure (RP §5.4: edges = aggregated file dependencies).
    Set<UUID> jsFiles = new HashSet<>();
    analyzedFiles.stream()
        .filter(a -> JS_LANGUAGES.contains(a.language()))
        .forEach(a -> jsFiles.add(a.fileId()));
    for (Facts.FileDependencyRow d : resolved.dependencies()) {
      if (d.toFileId() != null
          && jsFiles.contains(d.fromFileId())
          && !d.toFileId().equals(d.fromFileId())) {
        refs.add(new UUID[] {d.fromFileId(), d.toFileId()});
      }
    }
    return ModuleGraph.build(infos, refs, ModuleGraph.DEFAULT_DEPTH);
  }

  /** The single top folder every analyzed file shares (ZIP wrapper), or "". */
  static String wrapperFolder(List<AnalyzedFile> files) {
    String first = null;
    for (AnalyzedFile f : files) {
      int slash = f.path().indexOf('/');
      String head = slash < 0 ? "" : f.path().substring(0, slash);
      if (first == null) first = head;
      else if (!first.equals(head)) return "";
    }
    return first == null ? "" : first;
  }

  /**
   * JS/TS module (REPOSITORY_PROCESSING §5.4): the top-level directory under the nearest {@code
   * src/}, else the first directory below the wrapper folder; files directly in it form the wrapper
   * module.
   */
  static String jsModuleKey(String path, String wrapper) {
    int slash = path.lastIndexOf('/');
    List<String> dirs = slash < 0 ? List.of() : List.of(path.substring(0, slash).split("/"));
    int src = dirs.indexOf("src");
    if (src >= 0) {
      String srcDir = String.join("/", dirs.subList(0, src + 1));
      return src + 1 < dirs.size() ? srcDir + "/" + dirs.get(src + 1) : srcDir;
    }
    int base = !wrapper.isEmpty() && !dirs.isEmpty() && dirs.getFirst().equals(wrapper) ? 1 : 0;
    if (dirs.size() <= base) return dirs.isEmpty() ? "(root)" : wrapper;
    return String.join("/", dirs.subList(0, base + 1));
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
