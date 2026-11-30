package com.codementor.explanation.internal;

import com.codementor.ai.TaskType;
import com.codementor.analysis.CodeFacts;
import com.codementor.analysis.CodeFacts.Relation;
import com.codementor.analysis.CodeFacts.SymbolFact;
import com.codementor.analysis.OverviewFacts;
import com.codementor.grounding.ContextAssembler;
import com.codementor.grounding.ContextAssembler.Candidate;
import com.codementor.grounding.ContextAssembler.Packed;
import com.codementor.grounding.ContextAssembler.SensitiveContentException;
import com.codementor.grounding.EvidenceBlock;
import com.codementor.grounding.PromptText;
import com.codementor.grounding.TokenBudget;
import com.codementor.indexing.Retrieval;
import com.codementor.project.InventoryFile;
import com.codementor.project.Projects;
import com.codementor.shared.ApiException;
import com.codementor.shared.ErrorCode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * Context recipes per explanation target (RAG_SPECIFICATION.md §8.2, LESSON_GENERATION.md §5.1;
 * P6-03). Priorities: P0 target code (≤ 40%, truncated at a line boundary with an omission note),
 * P1 facts and the enclosing header, P2 direct structural neighbours (EXACT/NAME_MATCH only,
 * callees before callers), P3 retrieved chunks. Unused shares cascade; blocks are whole. Evidence
 * ids are renumbered E1… after packing, so the prompt and the citation validator agree.
 */
@Component
class ContextRecipes {

  /** RANGE targets: at most this many lines (API_CONTRACTS §6.3). */
  static final int MAX_RANGE_LINES = 400;

  static final Set<String> TYPE_KINDS =
      Set.of("CLASS", "INTERFACE", "ENUM", "RECORD", "ANNOTATION_TYPE", "TYPE_ALIAS", "COMPONENT");
  private static final Set<String> NEIGHBOUR_KINDS =
      Set.of(
          "CALLS", "INJECTS", "EXTENDS", "IMPLEMENTS", "MAPS_ENTITY", "REPOSITORY_FOR", "RENDERS");

  /** What to explain. Exactly the fields of its {@code type} are set. */
  record Target(
      String type,
      @Nullable String path,
      @Nullable UUID symbolId,
      @Nullable Integer startLine,
      @Nullable Integer endLine,
      @Nullable String concept) {}

  /** A related symbol for the UI's "Related code" (deterministic, never generated; FR-076). */
  record Related(
      UUID symbolId,
      String name,
      String kind,
      String relation,
      String direction,
      String confidence,
      String path,
      int line) {}

  /** Everything a generation needs, plus the cache key parts. */
  record Context(
      String targetType,
      String targetKey,
      String targetLabel,
      String template,
      TaskType task,
      @Nullable UUID fileId,
      @Nullable UUID symbolId,
      @Nullable Integer startLine,
      @Nullable Integer endLine,
      String contentSha256,
      String factsJson,
      List<EvidenceBlock> evidence,
      String evidenceBlocks,
      List<Related> related,
      boolean limited,
      Map<String, Object> templateVars) {}

  private final CodeFacts code;
  private final OverviewFacts overview;
  private final ContextAssembler assembler;
  private final Retrieval retrieval;
  private final Projects projects;

  ContextRecipes(
      CodeFacts code,
      OverviewFacts overview,
      ContextAssembler assembler,
      Retrieval retrieval,
      Projects projects) {
    this.code = code;
    this.overview = overview;
    this.assembler = assembler;
    this.retrieval = retrieval;
    this.projects = projects;
  }

  Context build(UUID projectId, Target target, String depth, int budgetTokens) {
    Map<String, InventoryFile> files = new LinkedHashMap<>();
    Map<UUID, InventoryFile> byId = new LinkedHashMap<>();
    for (InventoryFile f : projects.inventory(projectId)) {
      files.put(f.path(), f);
      byId.put(f.id(), f);
    }
    return switch (target.type()) {
      case "SYMBOL" -> symbol(projectId, target, depth, budgetTokens, byId);
      case "RANGE" -> range(projectId, target, depth, budgetTokens, files);
      case "FILE" -> file(projectId, target, depth, budgetTokens, files);
      case "CONCEPT" -> concept(projectId, target, depth, budgetTokens);
      default -> throw new ApiException(ErrorCode.VALIDATION_FAILED, "Unknown target type.");
    };
  }

  // ------------------------------------------------------------------------------------- SYMBOL

  private Context symbol(
      UUID projectId, Target t, String depth, int budget, Map<UUID, InventoryFile> byId) {
    SymbolFact s =
        code.symbol(projectId, require(t.symbolId(), "symbolId"))
            .orElseThrow(() -> new ApiException(ErrorCode.SYMBOL_NOT_FOUND, "Symbol not found."));
    InventoryFile file = citable(byId.get(s.fileId()));
    boolean type = TYPE_KINDS.contains(s.kind());
    List<Relation> relations = code.relations(projectId, s.id(), 15);

    Map<String, Object> facts = new LinkedHashMap<>();
    facts.put("symbol", symbolFacts(s));
    facts.put("file", file.path());
    facts.put("relations", relationFacts(relations));
    facts.put("technologies", technologies(projectId));
    if (type) facts.put("members", outline(code.fileSymbols(projectId, s.fileId()), s.id()));
    String factsJson = assembler.facts(facts);

    List<Candidate> candidates = new ArrayList<>();
    EvidenceBlock target =
        block(
            projectId,
            s.fileId(),
            s.startLine(),
            s.endLine(),
            s.kind(),
            s.qualifiedName(),
            "target");
    candidates.add(new Candidate(target, 0, 0.40));
    if (s.parentId() != null && !type) {
      code.symbol(projectId, s.parentId())
          .filter(p -> TYPE_KINDS.contains(p.kind()))
          .ifPresent(p ->
              addOptional(
                  candidates,
                  projectId,
                  p.fileId(),
                  p.startLine(),
                  Math.min(p.endLine(), p.startLine() + 8),
                  p.kind(),
                  p.qualifiedName(),
                  "enclosing type header",
                  1,
                  0.10));
    }
    neighbours(projectId, relations, candidates);
    retrieved(
        projectId, s.name() + " " + (s.signature() == null ? "" : s.signature()), candidates, 6);

    String label = (type ? s.kind().toLowerCase(Locale.ROOT) + " " : "") + display(s);
    return assemble(
        "SYMBOL",
        "symbol:" + s.qualifiedName(),
        label,
        "explanation.symbol",
        depth.equals("ADVANCED") ? TaskType.EXPLANATION_DEEP : TaskType.EXPLANATION,
        s.fileId(),
        s.id(),
        s.startLine(),
        s.endLine(),
        target,
        factsJson,
        candidates,
        budget,
        related(relations),
        false,
        depth,
        Map.of());
  }

  // -------------------------------------------------------------------------------------- RANGE

  private Context range(
      UUID projectId, Target t, String depth, int budget, Map<String, InventoryFile> files) {
    InventoryFile file = citable(files.get(require(t.path(), "path")));
    int start = require(t.startLine(), "startLine");
    int end = require(t.endLine(), "endLine");
    if (start < 1 || end < start)
      throw new ApiException(ErrorCode.VALIDATION_FAILED, "Invalid line range.");
    if (end - start + 1 > MAX_RANGE_LINES) {
      throw new ApiException(
          ErrorCode.VALIDATION_FAILED,
          "Select at most " + MAX_RANGE_LINES + " lines to explain.",
          "Explain the enclosing method or file instead.",
          Map.of("maxLines", MAX_RANGE_LINES));
    }
    SymbolFact enclosing = code.enclosing(projectId, file.id(), start, end).orElse(null);
    List<Relation> relations =
        enclosing == null ? List.of() : code.relations(projectId, enclosing.id(), 10);

    Map<String, Object> facts = new LinkedHashMap<>();
    facts.put("file", file.path());
    facts.put("selection", Map.of("startLine", start, "endLine", end));
    if (enclosing != null) facts.put("enclosingSymbol", symbolFacts(enclosing));
    facts.put("relations", relationFacts(relations));
    facts.put("technologies", technologies(projectId));
    String factsJson = assembler.facts(facts);

    List<Candidate> candidates = new ArrayList<>();
    EvidenceBlock target =
        block(
            projectId,
            file.id(),
            start,
            end,
            "RANGE",
            enclosing == null ? null : enclosing.qualifiedName(),
            "target");
    candidates.add(new Candidate(target, 0, 0.40));
    if (enclosing != null && (enclosing.startLine() < start || enclosing.endLine() > end)) {
      addOptional(
          candidates,
          projectId,
          file.id(),
          enclosing.startLine(),
          Math.min(enclosing.endLine(), enclosing.startLine() + 6),
          enclosing.kind(),
          enclosing.qualifiedName(),
          "enclosing " + enclosing.kind().toLowerCase(Locale.ROOT),
          1,
          0.10);
    }
    neighbours(projectId, relations, candidates);
    if (enclosing != null) retrieved(projectId, enclosing.name(), candidates, 4);

    Map<String, Object> vars = Map.of("start", target.startLine(), "end", target.endLine());
    return assemble(
        "RANGE",
        "range:" + file.id() + ":" + target.startLine() + "-" + target.endLine(),
        fileName(file.path()),
        "explanation.range",
        depth.equals("ADVANCED") ? TaskType.EXPLANATION_DEEP : TaskType.EXPLANATION,
        file.id(),
        enclosing == null ? null : enclosing.id(),
        target.startLine(),
        target.endLine(),
        target,
        factsJson,
        candidates,
        budget,
        related(relations),
        false,
        depth,
        vars);
  }

  // --------------------------------------------------------------------------------------- FILE

  private Context file(
      UUID projectId, Target t, String depth, int budget, Map<String, InventoryFile> files) {
    InventoryFile file = citable(files.get(require(t.path(), "path")));
    List<SymbolFact> symbols = code.fileSymbols(projectId, file.id());
    List<CodeFacts.FileLink> links = code.fileLinks(projectId, file.id(), 15);

    Map<String, Object> facts = new LinkedHashMap<>();
    facts.put("file", file.path());
    facts.put("language", file.language());
    facts.put("role", file.role());
    facts.put("outline", outline(symbols, null));
    facts.put(
        "imports",
        links.stream()
            .filter(l -> l.direction().equals("OUT"))
            .map(CodeFacts.FileLink::path)
            .toList());
    facts.put(
        "importedBy",
        links.stream()
            .filter(l -> l.direction().equals("IN"))
            .map(CodeFacts.FileLink::path)
            .toList());
    facts.put("technologies", technologies(projectId));
    String factsJson = assembler.facts(facts);

    int lines = symbols.stream().mapToInt(SymbolFact::endLine).max().orElse(1);
    lines = Math.max(lines, file.loc() == null ? 1 : file.loc());
    List<Candidate> candidates = new ArrayList<>();
    EvidenceBlock target =
        block(projectId, file.id(), 1, Math.max(lines, 1) + 200, "FILE", null, "target");
    candidates.add(new Candidate(target, 0, 0.60));
    List<Relation> fileRelations = new ArrayList<>();
    for (SymbolFact s : symbols) {
      if (s.parentId() == null && TYPE_KINDS.contains(s.kind()))
        fileRelations.addAll(code.relations(projectId, s.id(), 6));
    }
    neighbours(projectId, fileRelations, candidates);

    return assemble(
        "FILE",
        "file:" + file.id(),
        file.path(),
        "explanation.file",
        TaskType.EXPLANATION_DEEP,
        file.id(),
        null,
        null,
        null,
        target,
        factsJson,
        candidates,
        budget,
        related(fileRelations),
        false,
        depth,
        Map.of());
  }

  // ------------------------------------------------------------------------------------ CONCEPT

  private Context concept(UUID projectId, Target t, String depth, int budget) {
    String concept = require(t.concept(), "concept").strip();
    if (concept.isEmpty() || concept.length() > 200) {
      throw new ApiException(
          ErrorCode.VALIDATION_FAILED, "Describe the concept in 1–200 characters.");
    }
    OverviewFacts.ModuleGraph graph = overview.modules(projectId);
    Map<UUID, String> names = new LinkedHashMap<>();
    graph.nodes().forEach(n -> names.put(n.id(), n.label()));
    Map<String, Object> facts = new LinkedHashMap<>();
    facts.put("technologies", technologies(projectId));
    facts.put(
        "modules",
        graph.nodes().stream()
            .map(n ->
                Map.of(
                    "name",
                    n.label(),
                    "layer",
                    n.layer().toLowerCase(Locale.ROOT),
                    "files",
                    n.fileCount()))
            .toList());
    facts.put(
        "moduleDependencies",
        graph.edges().stream()
            .map(e -> names.get(e.from()) + " -> " + names.get(e.to()))
            .limit(30)
            .toList());
    facts.put(
        "routes",
        overview.routes(projectId).stream()
            .limit(15)
            .map(r ->
                (r.httpMethod() == null ? "" : r.httpMethod() + " ")
                    + r.path()
                    + (r.handler() == null ? "" : " → " + r.handler().name()))
            .toList());
    facts.put(
        "entryPoints",
        overview.entryPoints(projectId).stream()
            .limit(5)
            .map(e -> e.kind() + " " + e.path())
            .toList());
    String factsJson = assembler.facts(facts);

    List<Candidate> candidates = new ArrayList<>();
    Retrieval.Result r = retrieved(projectId, concept, candidates, 10);
    return assemble(
        "CONCEPT",
        "concept:" + concept.toLowerCase(Locale.ROOT),
        concept,
        "explanation.concept",
        TaskType.EXPLANATION_DEEP,
        null,
        null,
        null,
        null,
        null,
        factsJson,
        candidates,
        budget,
        List.of(),
        r.limited(),
        depth,
        Map.of());
  }

  // ---------------------------------------------------------------------------------- NARRATIVE

  /**
   * Overview narrative (PROMPT_DESIGN §5.4, FR-048): facts from the deterministic Overview only;
   * evidence is the README's opening and the entry points' headers. The content hash covers the
   * facts, so a re-analysis marks a cached narrative as possibly outdated.
   */
  Context narrative(UUID projectId, int budget) {
    Map<String, Object> facts = new LinkedHashMap<>();
    facts.put("technologies", technologies(projectId));
    OverviewFacts.ModuleGraph graph = overview.modules(projectId);
    facts.put(
        "modules",
        graph.nodes().stream()
            .map(n ->
                Map.of(
                    "name",
                    n.label(),
                    "layer",
                    n.layer().toLowerCase(Locale.ROOT),
                    "files",
                    n.fileCount()))
            .toList());
    List<OverviewFacts.EntryPoint> entries = overview.entryPoints(projectId);
    facts.put(
        "entryPoints",
        entries.stream()
            .limit(5)
            .map(e ->
                e.kind()
                    + " "
                    + e.path()
                    + (e.symbol() == null ? "" : " (" + e.symbol().name() + ")"))
            .toList());
    facts.put(
        "keyComponents",
        overview.keyComponents(projectId, 8).stream()
            .map(m ->
                m.symbol().kind().toLowerCase(Locale.ROOT)
                    + " "
                    + m.symbol().name()
                    + " — "
                    + m.symbol().path())
            .toList());
    facts.put(
        "routes",
        overview.routes(projectId).stream()
            .limit(10)
            .map(r -> (r.httpMethod() == null ? "" : r.httpMethod() + " ") + r.path())
            .toList());
    String factsJson = assembler.facts(facts);

    List<Candidate> candidates = new ArrayList<>();
    projects.inventory(projectId).stream()
        .filter(f -> !f.sensitive() && !f.ignored() && !f.binary())
        .filter(
            f -> f.path().toLowerCase(Locale.ROOT).matches("([^/]+/)?readme(\\.md|\\.txt|\\.rst)?"))
        .findFirst()
        .ifPresent(
            f -> addOptional(candidates, projectId, f.id(), 1, 60, "DOC", null, "README", 0, 0.45));
    for (OverviewFacts.EntryPoint e : entries.stream().limit(3).toList()) {
      int start = e.symbol() == null ? 1 : e.symbol().startLine();
      addOptional(
          candidates,
          projectId,
          e.fileId(),
          start,
          start + 15,
          "ENTRY_POINT",
          e.symbol() == null ? null : e.symbol().qualifiedName(),
          "entry point (" + e.kind() + ")",
          1,
          0.35);
    }
    return assemble(
        "PROJECT",
        "project",
        "this project",
        "overview.narrative",
        TaskType.EXPLANATION,
        null,
        null,
        null,
        null,
        null,
        factsJson,
        candidates,
        budget,
        List.of(),
        false,
        "INTERMEDIATE",
        Map.of());
  }

  /** Concept quick-explain (API_CONTRACTS §6.4): retrieval only, short answer. */
  Context quickConcept(UUID projectId, String concept, int budget) {
    Map<String, Object> facts = new LinkedHashMap<>();
    facts.put("technologies", technologies(projectId));
    String factsJson = assembler.facts(facts);
    List<Candidate> candidates = new ArrayList<>();
    Retrieval.Result r = retrieved(projectId, concept, candidates, 4);
    return assemble(
        "CONCEPT",
        "concept-quick:" + concept.toLowerCase(Locale.ROOT),
        PromptText.escape(concept),
        "concept.quick",
        TaskType.QUICK_TASK,
        null,
        null,
        null,
        null,
        null,
        factsJson,
        candidates,
        budget,
        List.of(),
        r.limited(),
        "INTERMEDIATE",
        Map.of());
  }

  // --------------------------------------------------------------------------------------- CHAT

  /** One earlier turn of the conversation (P5 history, RAG §8.2). */
  record Turn(String role, String content) {}

  /**
   * Tutor chat (PROMPT_DESIGN §5.2): optional code the learner pointed at (P0), retrieved chunks
   * for the standalone search query (P3), the recent conversation as escaped facts (≤ 6 turns).
   * Evidence is limited when nothing was pointed at and retrieval is WEAK/NONE (FR-081, AC-DD-04).
   */
  Context chat(
      UUID projectId,
      String question,
      String searchQuery,
      @Nullable Target pointedAt,
      List<Turn> history,
      int budget) {
    Map<String, Object> facts = new LinkedHashMap<>();
    facts.put("technologies", technologies(projectId));
    List<Candidate> candidates = new ArrayList<>();
    EvidenceBlock target = null;
    UUID fileId = null;
    UUID symbolId = null;
    if (pointedAt != null) {
      Context c = build(projectId, pointedAt, "INTERMEDIATE", budget / 2);
      if (!c.evidence().isEmpty()) {
        target = c.evidence().getFirst();
        candidates.add(new Candidate(target, 0, 0.35));
        facts.put("learnerIsLookingAt", c.targetLabel());
      }
      fileId = c.fileId();
      symbolId = c.symbolId();
    }
    List<Map<String, String>> turns = new ArrayList<>();
    for (Turn t : history.subList(Math.max(0, history.size() - 6), history.size())) {
      String text = t.content().length() > 400 ? t.content().substring(0, 400) + "…" : t.content();
      turns.add(Map.of("role", t.role().toLowerCase(Locale.ROOT), "text", text));
    }
    if (!turns.isEmpty()) facts.put("recentConversation", turns);
    String factsJson = assembler.facts(facts);
    Retrieval.Result r = retrieved(projectId, searchQuery, candidates, 8);
    boolean limited = target == null && r.limited();
    Map<String, Object> vars = new LinkedHashMap<>();
    vars.put("question", PromptText.escape(question));
    vars.put("limited", limited);
    Context c =
        assemble(
            "CHAT",
            "chat",
            "the learner's question",
            "chat.answer",
            TaskType.TUTOR_CHAT,
            fileId,
            symbolId,
            null,
            null,
            null,
            factsJson,
            candidates,
            budget,
            List.of(),
            limited,
            "INTERMEDIATE",
            vars);
    return c;
  }

  // ------------------------------------------------------------------------------------ helpers

  private Context assemble(
      String type,
      String key,
      String label,
      String template,
      TaskType task,
      @Nullable UUID fileId,
      @Nullable UUID symbolId,
      @Nullable Integer start,
      @Nullable Integer end,
      @Nullable EvidenceBlock target,
      String factsJson,
      List<Candidate> candidates,
      int budget,
      List<Related> related,
      boolean limited,
      String depth,
      Map<String, Object> extraVars) {
    int evidenceBudget = Math.max(200, budget - TokenBudget.code(factsJson));
    // P0 may be truncated at a line boundary to fit its share (the only block that can be cut).
    if (target != null) {
      Candidate p0 = candidates.getFirst();
      int cap = (int) (evidenceBudget * p0.shareCap());
      if (target.tokens() > cap)
        candidates.set(0, new Candidate(truncate(target, cap), 0, p0.shareCap()));
    }
    Packed packed = assembler.pack(dedupe(candidates), evidenceBudget);
    List<EvidenceBlock> blocks = new ArrayList<>();
    int n = 1;
    for (EvidenceBlock b : packed.blocks()) blocks.add(renumber(b, "E" + n++));
    String sha = sha256(key + "\n" + (target == null ? factsJson : target.text()));
    Map<String, Object> vars = new LinkedHashMap<>(extraVars);
    vars.put("target_label", label);
    vars.put("depth_instruction", depthInstruction(depth));
    vars.put("length_target", lengthTarget(depth));
    vars.put("facts_json", factsJson);
    StringBuilder rendered = new StringBuilder();
    for (EvidenceBlock b : blocks) {
      if (rendered.length() > 0) rendered.append("\n\n");
      rendered.append(b.render());
    }
    vars.put("evidence_blocks", rendered.toString());
    boolean noEvidence = blocks.isEmpty();
    return new Context(
        type,
        key,
        label,
        template,
        task,
        fileId,
        symbolId,
        target == null ? start : Integer.valueOf(target.startLine()),
        target == null
            ? end
            : Integer.valueOf(Math.min(target.endLine(), end == null ? target.endLine() : end)),
        sha,
        factsJson,
        blocks,
        rendered.toString(),
        related,
        limited || noEvidence,
        vars);
  }

  private EvidenceBlock block(
      UUID projectId,
      UUID fileId,
      int start,
      int end,
      String kind,
      @Nullable String symbol,
      String via) {
    try {
      EvidenceBlock b = assembler.evidence(projectId, fileId, start, end, "E0", kind, symbol, via);
      if (b == null) throw new ApiException(ErrorCode.FILE_NOT_FOUND, "The file can't be read.");
      return b;
    } catch (SensitiveContentException e) {
      throw sensitive();
    }
  }

  private void addOptional(
      List<Candidate> out,
      UUID projectId,
      UUID fileId,
      int start,
      int end,
      String kind,
      @Nullable String symbol,
      String via,
      int priority,
      double share) {
    try {
      EvidenceBlock b = assembler.evidence(projectId, fileId, start, end, "E0", kind, symbol, via);
      if (b != null) out.add(new Candidate(b, priority, share));
    } catch (SensitiveContentException e) {
      // Fail closed: a sensitive neighbour is never evidence.
    }
  }

  /** P2: direct neighbours with confident relations; callees (OUT) before callers (IN). */
  private void neighbours(UUID projectId, List<Relation> relations, List<Candidate> out) {
    int added = 0;
    for (String dir : List.of("OUT", "IN")) {
      for (Relation r : relations) {
        if (added >= 6) return;
        if (!r.direction().equals(dir) || r.other() == null || !NEIGHBOUR_KINDS.contains(r.kind()))
          continue;
        if (!r.confidence().equals("EXACT") && !r.confidence().equals("NAME_MATCH")) continue;
        var o = r.other();
        int end =
            TYPE_KINDS.contains(o.kind())
                ? Math.min(o.endLine(), o.startLine() + 25)
                : Math.min(o.endLine(), o.startLine() + 60);
        String via =
            r.kind()
                + (dir.equals("IN") ? " from " : " → ")
                + o.name()
                + " ("
                + r.confidence()
                + ")";
        int before = out.size();
        addOptional(
            out,
            projectId,
            o.fileId(),
            o.startLine(),
            end,
            o.kind(),
            o.qualifiedName(),
            via,
            2,
            0.25);
        if (out.size() > before) added++;
      }
    }
  }

  /** P3: retrieved chunks by fused score (sensitive files never appear in retrieval). */
  private Retrieval.Result retrieved(UUID projectId, String query, List<Candidate> out, int limit) {
    Retrieval.Result r;
    try {
      r = retrieval.retrieve(projectId, query, limit + 4);
    } catch (ApiException e) {
      if (e.code() == ErrorCode.PROJECT_NOT_READY)
        return new Retrieval.Result(List.of(), "NONE", "KEYWORD_ONLY");
      throw e;
    }
    int added = 0;
    for (Retrieval.Chunk c : r.chunks()) {
      if (added >= limit) break;
      int before = out.size();
      addOptional(
          out,
          projectId,
          c.fileId(),
          c.startLine(),
          c.endLine(),
          "CHUNK",
          c.symbolName(),
          "search (" + c.matchType().toLowerCase(Locale.ROOT) + ")",
          3,
          1.0);
      if (out.size() > before) added++;
    }
    return r;
  }

  /** Drops candidates fully inside an earlier (higher-priority) block of the same file. */
  static List<Candidate> dedupe(List<Candidate> candidates) {
    List<Candidate> out = new ArrayList<>();
    for (Candidate c : candidates) {
      boolean inside = false;
      for (Candidate k : out) {
        EvidenceBlock a = k.block();
        EvidenceBlock b = c.block();
        if (a.fileId().equals(b.fileId())
            && b.startLine() >= a.startLine()
            && b.endLine() <= a.endLine()) {
          inside = true;
          break;
        }
      }
      if (!inside) out.add(c);
    }
    return out;
  }

  /** Keeps whole lines from the start until {@code cap} tokens, then notes the omission. */
  static EvidenceBlock truncate(EvidenceBlock b, int cap) {
    String[] lines = b.text().split("\n", -1);
    StringBuilder kept = new StringBuilder();
    int last = b.startLine() - 1;
    for (String line : lines) {
      if (TokenBudget.code(kept + line + "\n") > cap - 20 && kept.length() > 0) break;
      kept.append(line).append('\n');
      last++;
    }
    int keptEnd = Math.max(b.startLine(), last);
    String text = kept.toString().stripTrailing();
    if (keptEnd < b.endLine())
      text += "\n… (lines " + (keptEnd + 1) + "–" + b.endLine() + " omitted to fit the context)";
    return new EvidenceBlock(
        b.id(),
        b.fileId(),
        b.path(),
        b.startLine(),
        keptEnd,
        b.kind(),
        b.symbol(),
        b.retrievedVia(),
        text,
        TokenBudget.code(text));
  }

  private static EvidenceBlock renumber(EvidenceBlock b, String id) {
    return new EvidenceBlock(
        id,
        b.fileId(),
        b.path(),
        b.startLine(),
        b.endLine(),
        b.kind(),
        b.symbol(),
        b.retrievedVia(),
        b.text(),
        b.tokens());
  }

  private List<String> technologies(UUID projectId) {
    return overview.technologies(projectId).stream()
        .map(OverviewFacts.TechnologyView::name)
        .limit(12)
        .toList();
  }

  private static Map<String, Object> symbolFacts(SymbolFact s) {
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("kind", s.kind());
    m.put("name", s.qualifiedName());
    if (s.signature() != null) m.put("signature", s.signature());
    if (!s.annotations().isEmpty()) m.put("annotations", s.annotations());
    if (!s.roles().isEmpty()) m.put("roles", s.roles());
    m.put("lines", s.startLine() + "-" + s.endLine());
    return m;
  }

  private static List<Map<String, Object>> relationFacts(List<Relation> relations) {
    List<Map<String, Object>> out = new ArrayList<>();
    for (Relation r : relations) {
      Map<String, Object> m = new LinkedHashMap<>();
      m.put("kind", r.direction().equals("IN") ? incoming(r.kind()) : r.kind());
      m.put(
          "target",
          r.other() != null
              ? display(r.other())
              : r.external() == null ? "(unresolved)" : r.external());
      m.put("confidence", r.confidence());
      if (r.line() != null) m.put("line", r.line());
      out.add(m);
    }
    return out;
  }

  /** The relation as seen from its target ("CALLS" → "CALLED_BY"). */
  static String incoming(String kind) {
    return switch (kind) {
      case "CALLS" -> "CALLED_BY";
      case "INJECTS" -> "INJECTED_INTO";
      case "EXTENDS" -> "EXTENDED_BY";
      case "IMPLEMENTS" -> "IMPLEMENTED_BY";
      case "INSTANTIATES" -> "INSTANTIATED_BY";
      case "RENDERS" -> "RENDERED_BY";
      default -> kind + "_BY";
    };
  }

  private static List<String> outline(List<SymbolFact> symbols, @Nullable UUID parent) {
    return symbols.stream()
        .filter(s ->
            !s.synthetic()
                && (parent == null
                    ? s.parentId() == null || TYPE_KINDS.contains(s.kind())
                    : parent.equals(s.parentId())))
        .limit(40)
        .map(s ->
            s.kind().toLowerCase(Locale.ROOT)
                + " "
                + (s.signature() != null ? s.signature() : s.name())
                + " (lines "
                + s.startLine()
                + "-"
                + s.endLine()
                + ")")
        .toList();
  }

  private static List<Related> related(List<Relation> relations) {
    List<Related> out = new ArrayList<>();
    for (Relation r : relations) {
      if (r.other() == null
          || !(r.confidence().equals("EXACT") || r.confidence().equals("NAME_MATCH"))) continue;
      var o = r.other();
      if (out.stream().anyMatch(x -> x.symbolId().equals(o.id()))) continue;
      out.add(
          new Related(
              o.id(),
              o.name(),
              o.kind(),
              r.kind(),
              r.direction(),
              r.confidence(),
              o.path(),
              o.startLine()));
    }
    return out;
  }

  private static String display(SymbolFact s) {
    String q = s.qualifiedName();
    int hash = q.indexOf('#');
    String owner = hash < 0 ? q : q.substring(0, hash);
    String simpleOwner = owner.substring(owner.lastIndexOf('.') + 1);
    return hash < 0
        ? simpleOwner
        : simpleOwner
            + "."
            + (s.signature() != null && s.signature().contains("(")
                ? s.name() + s.signature().substring(s.signature().indexOf('('))
                : s.name());
  }

  private static String display(com.codementor.analysis.SymbolSummary s) {
    String q = s.qualifiedName();
    int hash = q.indexOf('#');
    String owner = hash < 0 ? q : q.substring(0, hash);
    String simpleOwner = owner.substring(owner.lastIndexOf('.') + 1);
    return hash < 0 ? simpleOwner : simpleOwner + "." + s.name();
  }

  private static String fileName(String path) {
    return path.substring(path.lastIndexOf('/') + 1);
  }

  private static InventoryFile citable(@Nullable InventoryFile f) {
    if (f == null) throw new ApiException(ErrorCode.FILE_NOT_FOUND, "File not found.");
    if (f.sensitive()) throw sensitive();
    if (f.ignored() || f.binary()) {
      throw new ApiException(
          ErrorCode.VALIDATION_FAILED, "This file isn't analysed, so it can't be explained.");
    }
    return f;
  }

  private static ApiException sensitive() {
    return new ApiException(
        ErrorCode.FILE_SENSITIVE,
        "This file may contain secrets, so AI features are turned off for it.",
        "Explain a different file or symbol.",
        Map.of());
  }

  private static <T> T require(@Nullable T value, String field) {
    if (value == null)
      throw new ApiException(ErrorCode.VALIDATION_FAILED, "Missing " + field + ".");
    return value;
  }

  /** PROMPT_DESIGN.md §4 depth instructions. */
  static String depthInstruction(String depth) {
    return switch (depth) {
      case "BEGINNER" ->
          "Define every technical term the first time you use it. Use short sentences. Explain why before how. Assume knowledge of basic syntax only.";
      case "ADVANCED" ->
          "Be concise. Focus on design decisions, trade-offs, edge cases, performance and framework internals that matter here. Skip basics.";
      default ->
          "Assume the learner knows the language and basic framework concepts. Focus on how this code works and how it connects to the rest of the project.";
    };
  }

  /** LESSON_GENERATION.md §5.2 length targets. */
  static String lengthTarget(String depth) {
    return switch (depth) {
      case "BEGINNER" -> "250–500 words";
      case "ADVANCED" -> "150–350 words";
      default -> "200–400 words";
    };
  }

  static String sha256(String text) {
    try {
      return HexFormat.of()
          .formatHex(
              MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }
}
