package com.codementor.explanation.internal;

import com.codementor.ai.AiGateway;
import com.codementor.ai.GenerationRequest;
import com.codementor.ai.GenerationResult;
import com.codementor.explanation.internal.ContextRecipes.Context;
import com.codementor.explanation.internal.ContextRecipes.Target;
import com.codementor.explanation.internal.ExplanationRepository.NewRow;
import com.codementor.explanation.internal.ExplanationRepository.Row;
import com.codementor.explanation.internal.ExplanationWeb.CitationRef;
import com.codementor.explanation.internal.ExplanationWeb.EvidenceRef;
import com.codementor.explanation.internal.ExplanationWeb.ExplanationRequest;
import com.codementor.explanation.internal.ExplanationWeb.GeneratedText;
import com.codementor.explanation.internal.ExplanationWeb.RelatedCode;
import com.codementor.grounding.CitationValidator;
import com.codementor.grounding.CitationValidator.FileRef;
import com.codementor.grounding.EvidenceBlock;
import com.codementor.grounding.GenerationStreams;
import com.codementor.project.InventoryFile;
import com.codementor.project.ProjectStatus;
import com.codementor.project.Projects;
import com.codementor.shared.ApiException;
import com.codementor.shared.ErrorCode;
import com.codementor.shared.LearningActivity;
import com.codementor.shared.LocalUser;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * Deep Dive explanations (LESSON_GENERATION.md §5; FR-075–FR-083): cache lookup, grounded context,
 * streamed generation with citation filtering, section validation, and the cache write.
 */
@Service
class ExplanationService {

  /**
   * Evidence budget in tokens: the 8 192-token context of the explanation routes minus the output
   * allowance (1 200–1 600 + thinking allowance) and the system/task text (MODEL_ROUTING §4).
   */
  static final int EVIDENCE_BUDGET = 4_000;

  /**
   * Required sections per template (LESSON_GENERATION §5.1; mirrors the templates' front matter).
   */
  static final Map<String, List<String>> REQUIRED_SECTIONS =
      Map.of(
          "explanation.symbol", List.of("Purpose", "How it works", "Concepts", "Watch out for"),
          "explanation.range", List.of("Purpose", "How it works", "Concepts", "Watch out for"),
          "explanation.file", List.of("Purpose", "Structure", "Concepts", "Watch out for"),
          "explanation.concept",
              List.of("What it is", "How this project does it", "Why this design", "Watch out for"),
          "overview.narrative",
              List.of("What this project is", "How it is organised", "Where to start"));

  private final ApplicationEventPublisher events;
  private final ContextRecipes recipes;
  private final ExplanationRepository repository;
  private final GenerationStreams streams;
  private final AiGateway ai;
  private final Projects projects;

  ExplanationService(
      ContextRecipes recipes,
      ExplanationRepository repository,
      GenerationStreams streams,
      AiGateway ai,
      Projects projects,
      ApplicationEventPublisher events) {
    this.events = events;
    this.recipes = recipes;
    this.repository = repository;
    this.streams = streams;
    this.ai = ai;
    this.projects = projects;
  }

  /** Pre-stream checks throw (normal HTTP errors); everything after is streamed. */
  SseEmitter explain(UUID projectId, ExplanationRequest request) {
    requireReady(projectId);
    var t = request.target();
    Target target =
        new Target(t.type(), t.path(), t.symbolId(), t.startLine(), t.endLine(), t.concept());
    String depth = request.depth();
    Context c = recipes.build(projectId, target, depth, EVIDENCE_BUDGET);
    return generateOrReplay(
        projectId, "EXPLANATION", c, depth, Boolean.TRUE.equals(request.regenerate()));
  }

  /** FR-048: the Overview narrative, from deterministic facts, README and entry points. */
  SseEmitter narrative(UUID projectId, boolean regenerate) {
    requireReady(projectId);
    Context c = recipes.narrative(projectId, EVIDENCE_BUDGET);
    return generateOrReplay(projectId, "NARRATIVE", c, "INTERMEDIATE", regenerate);
  }

  GeneratedText narrative(UUID projectId) {
    requireExists(projectId);
    Row row =
        repository
            .latest(projectId, "NARRATIVE", "project", "INTERMEDIATE")
            .orElseThrow(() ->
                new ApiException(
                    ErrorCode.NARRATIVE_NOT_GENERATED,
                    "No AI summary has been generated for this project yet."));
    return view(row);
  }

  /** Concept quick-explain (API_CONTRACTS §6.4): a short, non-streamed answer with citations. */
  Map<String, Object> quickConcept(UUID projectId, String concept) {
    requireReady(projectId);
    String trimmed = concept.strip();
    if (trimmed.isEmpty() || trimmed.length() > 200) {
      throw new ApiException(
          ErrorCode.VALIDATION_FAILED, "Describe the concept in 1–200 characters.");
    }
    Context c = recipes.quickConcept(projectId, trimmed, 1_500);
    Map<String, Object> vars = new LinkedHashMap<>(c.templateVars());
    vars.put("level_label", "intermediate");
    vars.put("language", "English");
    GenerationResult r =
        ai.generate(GenerationRequest.ofTemplate(c.task(), projectId, c.template(), vars, true));
    CitationValidator.Result validated =
        new CitationValidator(c.evidence(), files(projectId)).validate(r.content());
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("concept", trimmed);
    out.put("markdown", validated.text());
    out.put("citations", citations(validated));
    out.put("limitedEvidence", c.limited());
    out.put("topicId", null);
    return out;
  }

  private SseEmitter generateOrReplay(
      UUID projectId, String kind, Context c, String depth, boolean regenerate) {
    int promptVersion = ai.promptVersion(c.template());
    if (!regenerate) {
      var cached = repository.latest(projectId, kind, c.targetKey(), depth);
      if (cached.isPresent()) {
        Row row = cached.get();
        repository.touch(row.id());
        boolean stale = stale(row, c.contentSha256(), ai.configuredModel(c.task()), promptVersion);
        if (kind.equals("EXPLANATION")) requested(projectId, row.id(), c, depth, true);
        return streams.replay(cachedMeta(row, c.task().name(), stale), done(row, "OK", null));
      }
    }
    CitationValidator validator = new CitationValidator(c.evidence(), files(projectId));
    Map<String, Object> vars = new LinkedHashMap<>(c.templateVars());
    vars.put("level_label", depth.toLowerCase(Locale.ROOT));
    vars.put("language", "English");
    GenerationRequest generation =
        GenerationRequest.ofTemplate(c.task(), projectId, c.template(), vars, true);
    List<EvidenceRef> evidence = evidenceRefs(c.evidence());
    List<RelatedCode> related = relatedCode(c.related());

    return streams.generate(
        generation,
        validator,
        new GenerationStreams.Handler() {
          @Override
          public Map<String, Object> meta(
              @Nullable String generationId, String model, boolean fallbackUsed) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("generationId", generationId);
            m.put("model", model);
            m.put("fallbackUsed", fallbackUsed);
            m.put("taskType", c.task().name());
            m.put("evidence", evidence);
            m.put("relatedCode", related);
            m.put("limitedEvidence", c.limited());
            m.put("cached", false);
            m.put("stale", false);
            return m;
          }

          @Override
          public Map<String, Object> done(GenerationStreams.Finished f) {
            GenerationResult r = f.result();
            String markdown = f.validated().text();
            String outcome = outcome(r, markdown, c.template());
            UUID id =
                repository.upsert(
                    new NewRow(
                        projectId,
                        kind,
                        c.targetType(),
                        c.targetKey(),
                        c.fileId(),
                        c.symbolId(),
                        c.startLine(),
                        c.endLine(),
                        depth,
                        c.contentSha256(),
                        r.model(),
                        c.template(),
                        promptVersion,
                        markdown,
                        citations(f.validated()),
                        evidence,
                        related,
                        c.limited(),
                        r.stopped(),
                        r.fallbackUsed()));
            if (kind.equals("EXPLANATION")) requested(projectId, id, c, depth, false);
            Map<String, Object> d = new LinkedHashMap<>();
            d.put("id", id);
            d.put("markdown", markdown);
            d.put("citations", citations(f.validated()));
            d.put("stats", stats(r, f.validated().rejections().size()));
            d.put("outcome", outcome);
            return d;
          }
        });
  }

  /** History (FR-111): an explanation the learner asked for, served from cache or generated. */
  private void requested(UUID projectId, UUID id, Context c, String depth, boolean cached) {
    events.publishEvent(
        new LearningActivity(
            LearningActivity.Type.EXPLANATION_REQUESTED,
            projectId,
            LocalUser.ID,
            null,
            "EXPLANATION",
            id,
            Map.of("targetType", c.targetType(), "depth", depth, "cached", cached)));
  }

  GeneratedText get(UUID projectId, UUID id) {
    if (!projects.exists(projectId))
      throw new ApiException(ErrorCode.PROJECT_NOT_FOUND, "Project not found.");
    Row row =
        repository
            .find(projectId, id)
            .orElseThrow(
                () -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "Explanation not found."));
    return view(row);
  }

  private GeneratedText view(Row row) {
    boolean stale =
        !row.model().equals(ai.configuredModel(taskFor(row)))
            || row.promptVersion() != ai.promptVersion(row.promptTemplate());
    return new GeneratedText(
        row.id(),
        row.bodyMd(),
        row.citations(),
        row.evidence(),
        row.related(),
        row.limitedEvidence(),
        row.model(),
        row.fallbackUsed(),
        row.stopped(),
        stale,
        row.createdAt());
  }

  // ------------------------------------------------------------------------------------ helpers

  void requireExists(UUID projectId) {
    if (!projects.exists(projectId))
      throw new ApiException(ErrorCode.PROJECT_NOT_FOUND, "Project not found.");
  }

  void requireReady(UUID projectId) {
    var summary =
        projects
            .summary(projectId)
            .orElseThrow(() -> new ApiException(ErrorCode.PROJECT_NOT_FOUND, "Project not found."));
    if (summary.status() != ProjectStatus.READY) {
      throw new ApiException(
          ErrorCode.PROJECT_NOT_READY,
          "This project is still being imported or analysed.",
          "Wait for the import to finish.",
          Map.of("status", summary.status().name()));
    }
  }

  /** Path-form citations resolve against the project's files (sensitive/ignored aren't citable). */
  java.util.function.Function<String, @Nullable FileRef> files(UUID projectId) {
    Map<String, FileRef> byPath = new HashMap<>();
    for (InventoryFile f : projects.inventory(projectId)) {
      int lines = f.lineCount() != null ? f.lineCount() : f.loc() != null ? f.loc() : 0;
      byPath.put(
          f.path(),
          new FileRef(f.id(), f.path(), lines, !f.sensitive() && !f.ignored() && !f.binary()));
    }
    return byPath::get;
  }

  /** STOPPED if cancelled; INCOMPLETE if cut off or a required section is missing; else OK. */
  static String outcome(GenerationResult r, String markdown, String template) {
    if (r.stopped()) return "STOPPED";
    if (r.truncated()) return "INCOMPLETE";
    for (String section : REQUIRED_SECTIONS.getOrDefault(template, List.of())) {
      if (!hasSection(markdown, section)) return "INCOMPLETE";
    }
    return "OK";
  }

  static boolean hasSection(String markdown, String section) {
    return Pattern.compile("(?im)^#{1,4}\\s*" + Pattern.quote(section) + "\\s*:?\\s*$")
        .matcher(markdown)
        .find();
  }

  static boolean stale(Row row, String sha, String configuredModel, int promptVersion) {
    return !row.contentSha256().equals(sha)
        || !row.model().equals(configuredModel)
        || row.promptVersion() != promptVersion;
  }

  private static com.codementor.ai.TaskType taskFor(Row row) {
    return switch (row.promptTemplate()) {
      case "explanation.file", "explanation.concept" -> com.codementor.ai.TaskType.EXPLANATION_DEEP;
      case "overview.narrative" -> com.codementor.ai.TaskType.EXPLANATION;
      default ->
          row.depth().equals("ADVANCED") && !row.kind().equals("NARRATIVE")
              ? com.codementor.ai.TaskType.EXPLANATION_DEEP
              : com.codementor.ai.TaskType.EXPLANATION;
    };
  }

  static Map<String, Object> cachedMeta(Row row, String task, boolean stale) {
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("generationId", null);
    m.put("model", row.model());
    m.put("fallbackUsed", row.fallbackUsed());
    m.put("taskType", task);
    m.put("evidence", row.evidence());
    m.put("relatedCode", row.related());
    m.put("limitedEvidence", row.limitedEvidence());
    m.put("cached", true);
    m.put("stale", stale);
    return m;
  }

  static Map<String, Object> done(Row row, String outcome, @Nullable Map<String, Object> stats) {
    Map<String, Object> d = new LinkedHashMap<>();
    d.put("id", row.id());
    d.put("markdown", row.bodyMd());
    d.put("citations", row.citations());
    d.put("stats", stats == null ? Map.of() : stats);
    d.put("outcome", row.stopped() ? "STOPPED" : outcome);
    return d;
  }

  static List<CitationRef> citations(CitationValidator.Result validated) {
    return validated.citations().stream()
        .map(c -> new CitationRef(c.marker(), c.fileId(), c.path(), c.startLine(), c.endLine()))
        .toList();
  }

  static List<EvidenceRef> evidenceRefs(List<EvidenceBlock> blocks) {
    return blocks.stream()
        .map(b ->
            new EvidenceRef(
                b.id(),
                b.fileId(),
                b.path(),
                b.startLine(),
                b.endLine(),
                b.symbol(),
                b.retrievedVia()))
        .toList();
  }

  static List<RelatedCode> relatedCode(List<ContextRecipes.Related> related) {
    return related.stream()
        .map(r ->
            new RelatedCode(
                r.symbolId(),
                r.name(),
                r.kind(),
                r.relation(),
                r.direction(),
                r.confidence(),
                r.path(),
                r.line()))
        .toList();
  }

  static Map<String, Object> stats(GenerationResult r, int citationsRemoved) {
    Map<String, Object> s = stats(r);
    // Raw citation validity is valid / (valid + removed) (AI_EVALUATION §3).
    s.put("citationsRemoved", citationsRemoved);
    return s;
  }

  static Map<String, Object> stats(GenerationResult r) {
    Map<String, Object> s = new LinkedHashMap<>();
    s.put("inputTokens", r.stats().inputTokens());
    s.put("outputTokens", r.stats().outputTokens());
    s.put("totalMs", r.stats().totalMs());
    s.put("firstContentMs", r.stats().firstContentMs());
    return s;
  }
}
