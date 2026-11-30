package com.codementor.lesson.internal;

import com.codementor.ai.AiGateway;
import com.codementor.ai.GenerationRequest;
import com.codementor.ai.GenerationResult;
import com.codementor.ai.StructuredOutput;
import com.codementor.ai.TaskType;
import com.codementor.analysis.CodeFacts;
import com.codementor.grounding.CitationValidator;
import com.codementor.grounding.CitationValidator.FileRef;
import com.codementor.grounding.ContextAssembler;
import com.codementor.grounding.ContextAssembler.Candidate;
import com.codementor.grounding.ContextAssembler.SensitiveContentException;
import com.codementor.grounding.EvidenceBlock;
import com.codementor.grounding.GenerationStreams;
import com.codementor.grounding.PromptText;
import com.codementor.grounding.TokenBudget;
import com.codementor.indexing.Retrieval;
import com.codementor.learning.Topics;
import com.codementor.learning.Topics.TopicContext;
import com.codementor.project.InventoryFile;
import com.codementor.project.Projects;
import com.codementor.shared.ApiException;
import com.codementor.shared.ErrorCode;
import com.codementor.shared.LocalUser;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * Lesson generation (LESSON_GENERATION.md §4; FR-059, FR-060): grounded context from the topic's
 * anchors, a streamed lesson with validated citations and verbatim excerpts, section/excerpt/
 * grounding checks with one regeneration, add-ons for missing optional parts, and a new version
 * that replaces the previous one only on success.
 */
@Service
class LessonService {

  private static final Logger log = LoggerFactory.getLogger(LessonService.class);
  static final String TEMPLATE = "lesson.generate";
  static final int EVIDENCE_BUDGET = 4_500;
  private static final Pattern CITE =
      Pattern.compile("\\{\\{cite:([0-9a-f-]{36}):(\\d+)-(\\d+)\\}\\}");

  /** Published after a lesson version becomes READY (drives prefetch of the next lesson, §4.4). */
  record LessonReady(UUID topicId, UUID projectId) {}

  /** Output of lesson.addon. */
  record Addon(
      @Nullable String analogy,
      List<String> commonMistakes,
      List<Map<String, String>> knowledgeChecks) {}

  /** The grounded input of one lesson. */
  record Context(
      TopicContext topic,
      List<EvidenceBlock> evidence,
      Set<String> anchorEvidenceIds,
      String factsJson,
      String evidenceBlocks,
      boolean anchored) {}

  private final Topics topics;
  private final LessonRepository repository;
  private final ContextAssembler assembler;
  private final Retrieval retrieval;
  private final CodeFacts code;
  private final Projects projects;
  private final GenerationStreams streams;
  private final AiGateway ai;
  private final org.springframework.context.ApplicationEventPublisher events;

  LessonService(
      Topics topics,
      LessonRepository repository,
      ContextAssembler assembler,
      Retrieval retrieval,
      CodeFacts code,
      Projects projects,
      GenerationStreams streams,
      AiGateway ai,
      org.springframework.context.ApplicationEventPublisher events) {
    this.topics = topics;
    this.repository = repository;
    this.assembler = assembler;
    this.retrieval = retrieval;
    this.code = code;
    this.projects = projects;
    this.streams = streams;
    this.ai = ai;
    this.events = events;
  }

  /** POST /topics/{id}/lesson: replay the READY lesson, or generate a new version (streamed). */
  SseEmitter generate(UUID topicId, @Nullable String depthParam, boolean regenerate) {
    TopicContext topic = requireTopic(topicId);
    if (!topic.pathActive()) {
      throw new ApiException(
          ErrorCode.PATH_ARCHIVED,
          "This path is archived, so its lessons are read-only.",
          "Open the active path to generate lessons.");
    }
    String depth = depthParam != null ? depthParam : topic.learnerLevel();
    if (!regenerate) {
      var ready = repository.ready(topicId);
      if (ready.isPresent())
        return streams.replay(
            meta(null, ready.get().model(), false, List.of(), true), done(ready.get(), "OK"));
    }
    Context c = context(topic);
    int promptVersion = ai.promptVersion(TEMPLATE);
    UUID lessonId =
        repository.startVersion(
            topicId,
            depth,
            ai.configuredModel(TaskType.LESSON_GENERATION),
            TEMPLATE,
            promptVersion);
    CitationValidator validator =
        new CitationValidator(c.evidence(), files(topic.projectId()), true);
    GenerationRequest request = request(topic, c, depth, true);
    List<Map<String, Object>> evidence = evidenceRefs(c.evidence());
    return streams.generate(
        request,
        validator,
        new GenerationStreams.Handler() {
          @Override
          public Map<String, Object> meta(
              @Nullable String generationId, String model, boolean fallbackUsed) {
            Map<String, Object> m =
                LessonService.meta(generationId, model, fallbackUsed, evidence, false);
            m.put("lessonId", lessonId);
            return m;
          }

          @Override
          public Map<String, Object> done(GenerationStreams.Finished f) {
            if (f.result().stopped()) {
              repository.markFailed(lessonId);
              Map<String, Object> d = new LinkedHashMap<>();
              d.put("id", lessonId);
              d.put("markdown", f.validated().text());
              d.put("citations", List.of());
              d.put("outcome", "STOPPED");
              return d;
            }
            try {
              Finished finished = finish(topic, c, validator, depth, f.result(), f.validated());
              repository.markReady(
                  lessonId,
                  topicId,
                  finished.model(),
                  finished.markdown(),
                  finished.sections(),
                  finished.words(),
                  finished.references());
              events.publishEvent(new LessonReady(topic.topicId(), topic.projectId()));
              Map<String, Object> d =
                  LessonService.this.done(repository.ready(topicId).orElseThrow(), "OK");
              // Evaluation stats (AI_EVALUATION §3): raw citation validity, excerpts, regeneration.
              Map<String, Object> stats = new LinkedHashMap<>();
              stats.put("citationsRemoved", finished.citationsRemoved());
              stats.put("excerpts", finished.excerpts());
              stats.put("words", finished.words());
              stats.put("regenerated", finished.regenerated());
              stats.put("totalMs", f.result().stats().totalMs());
              stats.put("firstContentMs", f.result().stats().firstContentMs());
              d.put("stats", stats);
              return d;
            } catch (ApiException e) {
              repository.markFailed(lessonId);
              throw e;
            }
          }
        });
  }

  /** The validated, complete lesson. */
  record Finished(
      String markdown,
      LessonSections.Sections sections,
      int words,
      List<LessonRepository.Reference> references,
      String model,
      boolean regenerated,
      int citationsRemoved,
      int excerpts) {}

  /**
   * §4.3 steps 2–8: sections, excerpts and grounding (one non-streamed regeneration if they fail),
   * add-ons for optional parts, references. Throws INVALID_OUTPUT if the regeneration fails too.
   */
  Finished finish(
      TopicContext topic,
      Context c,
      CitationValidator validator,
      String depth,
      GenerationResult first,
      CitationValidator.Result validated) {
    String model = first.model();
    CitationValidator.Result result = validated;
    String problem = problem(c, result);
    if (problem != null) {
      log.info("Lesson for topic {} needs a regeneration: {}", topic.topicId(), problem);
      GenerationResult again = ai.generate(request(topic, c, depth, true));
      model = again.model();
      result = validator.validate(again.content());
      String still = problem(c, result);
      if (still != null) {
        throw new ApiException(
            ErrorCode.INVALID_OUTPUT,
            "The lesson didn't meet the quality checks (" + still + "), even after one retry.",
            "Try again, or choose another model for Lessons & paths in AI settings. Your previous lesson is kept.",
            Map.of("problem", still));
      }
    }
    String markdown = result.text();
    LessonSections.Sections sections = LessonSections.parse(markdown);
    List<String> missing = sections.missingOptional();
    if (!missing.isEmpty()) sections = addons(topic, markdown, sections, missing);
    int words = LessonSections.wordCount(markdown);
    if (words < 350 || words > 1_400)
      log.info("Lesson for topic {} has {} words (target 350–1 400)", topic.topicId(), words);
    return new Finished(
        markdown,
        sections,
        words,
        references(c, result),
        model,
        problem != null,
        result.rejections().size(),
        result.excerpts().size());
  }

  /** Null when the lesson passes §4.3 steps 3, 5 and 6; else what's wrong. */
  static @Nullable String problem(Context c, CitationValidator.Result r) {
    LessonSections.Sections s = LessonSections.parse(r.text());
    List<String> missing = s.missingRequired();
    if (!missing.isEmpty()) return "missing sections: " + String.join(", ", missing);
    if (c.anchored()) {
      if (r.excerpts().isEmpty()) return "no code excerpt from the project";
      Set<String> used = new LinkedHashSet<>();
      r.excerpts().forEach(e -> used.add(e.evidenceId()));
      r.citations()
          .forEach(x -> {
            if (x.evidenceId() != null) used.add(x.evidenceId());
          });
      used.retainAll(c.anchorEvidenceIds());
      if (used.isEmpty()) return "doesn't use the topic's own code";
    }
    return null;
  }

  private LessonSections.Sections addons(
      TopicContext topic, String markdown, LessonSections.Sections s, List<String> missing) {
    try {
      Map<String, Object> vars = new LinkedHashMap<>();
      vars.put("topic_title", PromptText.escape(topic.title()));
      vars.put("missing", String.join(", ", missing));
      String plain = CITE.matcher(markdown).replaceAll("");
      vars.put(
          "lesson_excerpt",
          PromptText.escape(plain.length() > 6_000 ? plain.substring(0, 6_000) : plain));
      vars.put(
          "schema_summary",
          "{\"analogy\": string|null, \"commonMistakes\": string[] (≤4), \"knowledgeChecks\": [{\"question\", \"answer\"}] (≤3)}");
      Addon a =
          ai.generateStructured(
                  GenerationRequest.ofTemplate(
                      TaskType.QUICK_TASK, topic.projectId(), "lesson.addon", vars, true),
                  new StructuredOutput<>("lesson-addon", Addon.class))
              .value();
      String analogy =
          s.analogy() != null || a.analogy() == null || a.analogy().isBlank()
              ? s.analogy()
              : a.analogy().strip();
      String mistakes =
          s.commonMistakes() != null || a.commonMistakes().isEmpty()
              ? s.commonMistakes()
              : String.join("\n", a.commonMistakes().stream().map(m -> "- " + m.strip()).toList());
      List<LessonSections.Check> checks = s.knowledgeChecks();
      if (checks.isEmpty()) {
        checks = new ArrayList<>();
        for (Map<String, String> q : a.knowledgeChecks()) {
          String question = q.getOrDefault("question", "").strip();
          String answer = q.getOrDefault("answer", "").strip();
          if (!question.isEmpty() && !answer.isEmpty())
            checks.add(new LessonSections.Check(question, answer));
        }
      }
      return new LessonSections.Sections(
          s.concept(),
          s.whyItExists(),
          s.implementation(),
          s.walkthrough(),
          analogy,
          mistakes,
          s.summary(),
          checks);
    } catch (ApiException e) {
      // §4.3 step 4: optional parts are omitted when the add-on fails.
      log.info(
          "Lesson add-on for topic {} failed ({}); optional parts omitted",
          topic.topicId(),
          e.code());
      return s;
    }
  }

  // --------------------------------------------------------------------------------- context

  /**
   * LESSON_GENERATION §4.2 recipe: anchor evidence (P0, the topic's own code), structural
   * neighbours of anchored symbols (P2, EXACT/NAME_MATCH), 2–4 retrieved related chunks (P3).
   * Evidence ids are renumbered E1… after packing.
   */
  Context context(TopicContext topic) {
    List<Candidate> candidates = new ArrayList<>();
    List<EvidenceBlock> anchorBlocks = new ArrayList<>();
    for (Topics.Anchor a : topic.anchors()) {
      if (!a.valid() || anchorBlocks.size() >= 3) continue;
      EvidenceBlock b =
          block(
              topic.projectId(),
              a.fileId(),
              a.startLine(),
              Math.min(a.endLine(), a.startLine() + 80),
              "ANCHOR",
              a.symbol(),
              "anchor");
      if (b != null) {
        anchorBlocks.add(b);
        candidates.add(new Candidate(b, 0, 0.55));
      }
    }
    Map<String, UUID> symbolIds = new HashMap<>();
    if (!anchorBlocks.isEmpty()) {
      for (CodeFacts.SymbolFact s : code.symbols(topic.projectId()))
        symbolIds.putIfAbsent(s.qualifiedName(), s.id());
    }
    int neighbours = 0;
    for (Topics.Anchor a : topic.anchors()) {
      if (!a.valid() || a.symbol() == null || neighbours >= 4) continue;
      UUID id = symbolIds.get(a.symbol());
      if (id == null) continue;
      for (CodeFacts.Relation r : code.relations(topic.projectId(), id, 6)) {
        if (neighbours >= 4
            || r.other() == null
            || !(r.confidence().equals("EXACT") || r.confidence().equals("NAME_MATCH"))) continue;
        var o = r.other();
        EvidenceBlock b =
            block(
                topic.projectId(),
                o.fileId(),
                o.startLine(),
                Math.min(o.endLine(), o.startLine() + 40),
                o.kind(),
                o.qualifiedName(),
                r.kind() + (r.direction().equals("IN") ? " from " : " → ") + o.name());
        if (b != null) {
          candidates.add(new Candidate(b, 2, 0.25));
          neighbours++;
        }
      }
    }
    try {
      String query = topic.title() + " " + String.join(" ", topic.conceptLabels());
      int added = 0;
      for (Retrieval.Chunk chunk : retrieval.retrieve(topic.projectId(), query, 8).chunks()) {
        if (added >= 4) break;
        EvidenceBlock b =
            block(
                topic.projectId(),
                chunk.fileId(),
                chunk.startLine(),
                chunk.endLine(),
                "CHUNK",
                chunk.symbolName(),
                "search");
        if (b != null) {
          candidates.add(new Candidate(b, 3, 1.0));
          added++;
        }
      }
    } catch (ApiException e) {
      if (e.code() != ErrorCode.PROJECT_NOT_READY) throw e;
    }

    Map<String, Object> facts = new LinkedHashMap<>();
    facts.put("topic", topic.title());
    if (topic.description() != null) facts.put("description", topic.description());
    facts.put("objectives", topic.objectives());
    facts.put("concepts", topic.conceptLabels());
    facts.put("difficulty", topic.difficulty().toLowerCase(Locale.ROOT));
    facts.put("prerequisites", topic.prerequisiteTitles());
    facts.put("estimatedMinutes", topic.estMinutes());
    String factsJson = assembler.facts(facts);

    var packed =
        assembler.pack(
            dedupe(candidates), Math.max(500, EVIDENCE_BUDGET - TokenBudget.code(factsJson)));
    List<EvidenceBlock> blocks = new ArrayList<>();
    Set<String> anchorIds = new LinkedHashSet<>();
    int n = 1;
    for (EvidenceBlock b : packed.blocks()) {
      EvidenceBlock r =
          new EvidenceBlock(
              "E" + n++,
              b.fileId(),
              b.path(),
              b.startLine(),
              b.endLine(),
              b.kind(),
              b.symbol(),
              b.retrievedVia(),
              b.text(),
              b.tokens());
      blocks.add(r);
      if (b.retrievedVia().equals("anchor")) anchorIds.add(r.id());
    }
    StringBuilder rendered = new StringBuilder();
    for (EvidenceBlock b : blocks) {
      if (rendered.length() > 0) rendered.append("\n\n");
      rendered.append(b.render());
    }
    return new Context(
        topic, blocks, anchorIds, factsJson, rendered.toString(), !anchorIds.isEmpty());
  }

  private GenerationRequest request(
      TopicContext topic, Context c, String depth, boolean interactive) {
    Map<String, Object> vars = new LinkedHashMap<>();
    vars.put("level_label", depth.toLowerCase(Locale.ROOT));
    vars.put("language", "English");
    vars.put("topic_title", PromptText.escape(topic.title()));
    vars.put("depth_instruction", depthInstruction(depth));
    vars.put("objectives", PromptText.escape(String.join("; ", topic.objectives())));
    vars.put("facts_json", c.factsJson());
    vars.put("evidence_blocks", c.evidenceBlocks());
    // The placeholder is literal text for the model (Mustache would read it as a variable).
    vars.put("excerpt_syntax", "{{excerpt:E#:start-end}}");
    return GenerationRequest.ofTemplate(
        TaskType.LESSON_GENERATION, topic.projectId(), TEMPLATE, vars, interactive);
  }

  /** The non-streamed generation used by prefetch (background priority). */
  GenerationRequest backgroundRequest(TopicContext topic, Context c) {
    return request(topic, c, topic.learnerLevel(), false);
  }

  private @Nullable EvidenceBlock block(
      UUID projectId,
      UUID fileId,
      int start,
      int end,
      String kind,
      @Nullable String symbol,
      String via) {
    try {
      return assembler.evidence(projectId, fileId, start, end, "E0", kind, symbol, via);
    } catch (SensitiveContentException e) {
      return null; // fail closed: never evidence
    }
  }

  private static List<Candidate> dedupe(List<Candidate> candidates) {
    List<Candidate> out = new ArrayList<>();
    for (Candidate c : candidates) {
      boolean inside =
          out.stream()
              .anyMatch(k ->
                  k.block().fileId().equals(c.block().fileId())
                      && c.block().startLine() >= k.block().startLine()
                      && c.block().endLine() <= k.block().endLine());
      if (!inside) out.add(c);
    }
    return out;
  }

  private static List<LessonRepository.Reference> references(
      Context c, CitationValidator.Result r) {
    List<LessonRepository.Reference> out = new ArrayList<>();
    int pos = 0;
    for (var e : r.excerpts())
      out.add(
          new LessonRepository.Reference(
              "EXCERPT", pos++, e.evidenceId(), e.fileId(), e.path(), e.startLine(), e.endLine()));
    for (var x : r.citations())
      out.add(
          new LessonRepository.Reference(
              "CITATION", pos++, x.evidenceId(), x.fileId(), x.path(), x.startLine(), x.endLine()));
    for (Topics.Anchor a : c.topic().anchors()) {
      if (a.valid())
        out.add(
            new LessonRepository.Reference(
                "ANCHOR", pos++, null, a.fileId(), a.path(), a.startLine(), a.endLine()));
    }
    return out;
  }

  // ----------------------------------------------------------------------------------- views

  TopicContext requireTopic(UUID topicId) {
    return topics
        .context(topicId, LocalUser.ID)
        .orElseThrow(() -> new ApiException(ErrorCode.TOPIC_NOT_FOUND, "Topic not found."));
  }

  Function<String, @Nullable FileRef> files(UUID projectId) {
    Map<String, FileRef> byPath = new HashMap<>();
    for (InventoryFile f : projects.inventory(projectId)) {
      int lines = f.lineCount() != null ? f.lineCount() : f.loc() != null ? f.loc() : 0;
      byPath.put(
          f.path(),
          new FileRef(f.id(), f.path(), lines, !f.sensitive() && !f.ignored() && !f.binary()));
    }
    return byPath::get;
  }

  static Map<String, Object> meta(
      @Nullable String generationId,
      @Nullable String model,
      boolean fallbackUsed,
      List<Map<String, Object>> evidence,
      boolean cached) {
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("generationId", generationId);
    m.put("model", model);
    m.put("fallbackUsed", fallbackUsed);
    m.put("taskType", TaskType.LESSON_GENERATION.name());
    m.put("evidence", evidence);
    m.put("relatedCode", List.of());
    m.put("limitedEvidence", false);
    m.put("cached", cached);
    return m;
  }

  Map<String, Object> done(LessonRepository.Row row, String outcome) {
    Map<String, Object> d = new LinkedHashMap<>();
    d.put("id", row.id());
    d.put("markdown", row.bodyMd() == null ? "" : row.bodyMd());
    d.put("citations", citations(row));
    d.put("outcome", outcome);
    d.put("version", row.version());
    return d;
  }

  List<Map<String, Object>> citations(LessonRepository.Row row) {
    List<Map<String, Object>> out = new ArrayList<>();
    for (var r : repository.references(row.id())) {
      if (r.kind().equals("ANCHOR")) continue;
      Map<String, Object> c = new LinkedHashMap<>();
      c.put("marker", "{{cite:" + r.fileId() + ":" + r.startLine() + "-" + r.endLine() + "}}");
      c.put("fileId", r.fileId());
      c.put("path", r.path());
      c.put("startLine", r.startLine());
      c.put("endLine", r.endLine());
      out.add(c);
    }
    return out;
  }

  static List<Map<String, Object>> evidenceRefs(List<EvidenceBlock> blocks) {
    List<Map<String, Object>> out = new ArrayList<>();
    for (EvidenceBlock b : blocks) {
      Map<String, Object> m = new LinkedHashMap<>();
      m.put("id", b.id());
      m.put("fileId", b.fileId());
      m.put("path", b.path());
      m.put("startLine", b.startLine());
      m.put("endLine", b.endLine());
      m.put("symbol", b.symbol());
      m.put("retrievedVia", b.retrievedVia());
      out.add(m);
    }
    return out;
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

  static Matcher citeMatcher(String s) {
    return CITE.matcher(s);
  }
}
