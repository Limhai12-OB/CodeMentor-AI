package com.codementor.assessment.internal;

import com.codementor.ai.AiGateway;
import com.codementor.ai.GenerationRequest;
import com.codementor.ai.StructuredOutput;
import com.codementor.ai.TaskType;
import com.codementor.assessment.internal.QuizValidator.Generated;
import com.codementor.assessment.internal.QuizValidator.GeneratedQuiz;
import com.codementor.assessment.internal.QuizValidator.Valid;
import com.codementor.codeintel.Mutations;
import com.codementor.grounding.CitationValidator;
import com.codementor.grounding.ContextAssembler;
import com.codementor.grounding.ContextAssembler.Candidate;
import com.codementor.grounding.ContextAssembler.SensitiveContentException;
import com.codementor.grounding.EvidenceBlock;
import com.codementor.grounding.PromptText;
import com.codementor.indexing.Retrieval;
import com.codementor.jobs.JobContext;
import com.codementor.jobs.JobHandler;
import com.codementor.jobs.JobType;
import com.codementor.learning.Topics;
import com.codementor.learning.Topics.TopicContext;
import com.codementor.project.InventoryFile;
import com.codementor.project.Projects;
import com.codementor.shared.ApiException;
import com.codementor.shared.ErrorCode;
import com.codementor.shared.LocalUser;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * Quiz generation (ASSESSMENT_ENGINE.md §4; FR-091–FR-095, AC-QZ-01/02): context from the topic's
 * anchors, deterministic mutations for debugging questions, generation (schema + one repair),
 * semantic validation, blind verification by a second model without the keys, and one targeted
 * regeneration of the missing questions. At most 4 model calls; fewer than 3 valid questions fails.
 */
@Component
class QuizGenerationJob implements JobHandler {

  private static final Logger log = LoggerFactory.getLogger(QuizGenerationJob.class);
  static final int MIN_VALID = 3;
  static final int EVIDENCE_BUDGET = 3_500;
  static final String TEMPLATE = "quiz.generate";

  /**
   * One schema branch per question type, every field required: Ollama decodes against it, and with
   * optional fields small models left out options, keys and excerpts (DS-QZ run 1, P8-17).
   */
  static final String SCHEMA = "quiz-generate-v2";

  /** Verifier output (quiz-verify.schema.json). */
  record VerifyAnswer(
      String questionId, @Nullable Integer choice, String confidence, @Nullable String issue) {}

  record VerifyResult(List<VerifyAnswer> answers) {}

  /** A deterministic modification offered to the model (§4.4). */
  record MutationFact(
      String id,
      String evidence,
      String operator,
      int line,
      String before,
      String after,
      String description) {}

  record Context(
      TopicContext topic,
      List<EvidenceBlock> evidence,
      Map<String, EvidenceBlock> byId,
      String factsJson,
      String evidenceBlocks,
      List<MutationFact> mutations) {}

  private final Topics topics;
  private final QuizRepository repository;
  private final ContextAssembler assembler;
  private final Retrieval retrieval;
  private final Mutations mutations;
  private final AiGateway ai;
  private final JsonMapper json;
  private final Projects projects;

  QuizGenerationJob(
      Topics topics,
      QuizRepository repository,
      ContextAssembler assembler,
      Retrieval retrieval,
      Mutations mutations,
      AiGateway ai,
      JsonMapper json,
      Projects projects) {
    this.topics = topics;
    this.repository = repository;
    this.assembler = assembler;
    this.retrieval = retrieval;
    this.mutations = mutations;
    this.ai = ai;
    this.json = json;
    this.projects = projects;
  }

  @Override
  public JobType type() {
    return JobType.GENERATE_QUIZ;
  }

  @Override
  public void run(JobContext ctx) throws Exception {
    UUID quizId = UUID.fromString(String.valueOf(ctx.params().get("quizId")));
    int count = Integer.parseInt(String.valueOf(ctx.params().getOrDefault("count", "5")));
    try {
      if (ctx.params().get("concepts") != null) {
        List<UUID> topicIds = new ArrayList<>();
        for (String id : String.valueOf(ctx.params().get("topicIds")).split(","))
          if (!id.isBlank()) topicIds.add(UUID.fromString(id.strip()));
        List<String> concepts = List.of(String.valueOf(ctx.params().get("concepts")).split(","));
        weakAreas(ctx, quizId, topicIds, concepts, count);
      } else {
        UUID topicId = UUID.fromString(String.valueOf(ctx.params().get("topicId")));
        generate(ctx, quizId, topicId, count, plannedTypes(ctx, count));
      }
    } catch (Exception e) {
      repository.fail(quizId);
      throw e;
    }
  }

  private List<String> plannedTypes(JobContext ctx, int count) {
    Object t = ctx.params().get("types");
    if (t != null && !String.valueOf(t).isBlank()) return List.of(String.valueOf(t).split(","));
    return List.of();
  }

  void generate(JobContext ctx, UUID quizId, UUID topicId, int count, List<String> requested) {
    ctx.stage("CONTEXT");
    TopicContext topic =
        topics
            .context(topicId, LocalUser.ID)
            .orElseThrow(() -> new ApiException(ErrorCode.TOPIC_NOT_FOUND, "Topic not found."));
    generate(ctx, quizId, topic, repository.recentPrompts(topicId, 2), count, requested);
  }

  /**
   * FR-099: one quiz across the topics that cover the learner's weak concepts. Their contexts are
   * merged (anchors interleaved so every topic contributes) and the questions are tagged with the
   * weak concepts; validation and blind verification are the same as for a topic quiz.
   */
  void weakAreas(
      JobContext ctx, UUID quizId, List<UUID> topicIds, List<String> concepts, int count) {
    ctx.stage("CONTEXT");
    List<TopicContext> contexts = new ArrayList<>();
    List<String> previous = new ArrayList<>();
    for (UUID id : topicIds) {
      topics.context(id, LocalUser.ID).ifPresent(contexts::add);
      previous.addAll(repository.recentPrompts(id, 1));
    }
    if (contexts.isEmpty())
      throw new ApiException(ErrorCode.TOPIC_NOT_FOUND, "The topics for your weak areas are gone.");
    generate(ctx, quizId, merged(contexts, concepts), previous, count, List.of());
  }

  static TopicContext merged(List<TopicContext> contexts, List<String> concepts) {
    TopicContext first = contexts.getFirst();
    Map<String, String> labels = new LinkedHashMap<>();
    List<String> objectives = new ArrayList<>();
    List<Topics.Anchor> anchors = new ArrayList<>();
    for (TopicContext t : contexts) {
      for (int i = 0; i < t.conceptKeys().size() && i < t.conceptLabels().size(); i++)
        labels.putIfAbsent(t.conceptKeys().get(i), t.conceptLabels().get(i));
      for (String o : t.objectives())
        if (objectives.size() < 6 && !objectives.contains(o)) objectives.add(o);
    }
    // Interleave valid anchors: the first of each topic, then the second of each, …
    for (int round = 0; anchors.size() < 6; round++) {
      boolean any = false;
      for (TopicContext t : contexts) {
        List<Topics.Anchor> valid = t.anchors().stream().filter(Topics.Anchor::valid).toList();
        if (round < valid.size()) {
          anchors.add(valid.get(round));
          any = true;
        }
      }
      if (!any) break;
    }
    List<String> keys = concepts.stream().map(String::strip).filter(k -> !k.isEmpty()).toList();
    List<String> conceptLabels = keys.stream().map(k -> labels.getOrDefault(k, k)).toList();
    return new TopicContext(
        first.topicId(),
        first.projectId(),
        first.pathId(),
        first.pathActive(),
        "your weak areas: " + String.join(", ", conceptLabels),
        null,
        first.difficulty(),
        first.estMinutes(),
        objectives,
        conceptLabels,
        keys,
        List.of(),
        anchors,
        false,
        first.learnerLevel(),
        first.status());
  }

  void generate(
      JobContext ctx,
      UUID quizId,
      TopicContext topic,
      List<String> previous,
      int count,
      List<String> requested) {
    Context c = context(topic);
    List<String> types =
        requested.isEmpty()
            ? defaultTypes(
                count,
                !c.evidence().isEmpty() && topic.anchors().stream().anyMatch(Topics.Anchor::valid),
                !c.mutations().isEmpty())
            : requested;
    Set<String> topicConcepts = new HashSet<>(conceptKeys(topic));
    String primary = conceptKeys(topic).isEmpty() ? "general" : conceptKeys(topic).getFirst();
    Set<Integer> mutationLines = new HashSet<>();
    c.mutations().forEach(m -> mutationLines.add(m.line()));

    ctx.stage("GENERATING");
    ctx.message("Writing questions about “" + topic.title() + "”…");
    List<Generated> generated = generateQuestions(topic, c, types);
    ctx.stage("VALIDATING");
    var validated =
        QuizValidator.validate(
            generated, c.byId(), topicConcepts, primary, previous, mutationLines);
    validated.dropped().forEach(d -> log.info("Quiz {}: dropped {}", quizId, d));
    String verifier = ai.configuredModel(TaskType.QUIZ_VERIFICATION);
    ctx.stage("VERIFYING");
    List<Kept> kept = verify(topic, c, validated.valid());
    // Evaluation counters (AI_EVALUATION §3: validity after semantic validation, verifier
    // agreement).
    int generatedTotal = generated.size();
    int validTotal = validated.valid().size();
    int verifiedTotal = kept.size();

    // Prefer unbiased questions; biased ones (long key) only if needed to reach the minimum.
    List<Kept> chosen =
        new ArrayList<>(kept.stream().filter(k -> !k.valid().keyLengthBias()).toList());
    int missing = count - chosen.size();
    if (missing > 0) {
      ctx.stage("REGENERATING");
      ctx.message("Replacing " + missing + " question(s) that didn't pass the checks…");
      List<String> retryTypes = types.subList(0, Math.min(types.size(), missing));
      List<String> all = new ArrayList<>(previous);
      chosen.forEach(k -> all.add(k.valid().q().prompt()));
      var second =
          QuizValidator.validate(
              generateQuestions(topic, c, retryTypes),
              c.byId(),
              topicConcepts,
              primary,
              all,
              mutationLines);
      second.dropped().forEach(d -> log.info("Quiz {}: dropped on retry {}", quizId, d));
      List<Kept> secondKept = verify(topic, c, second.valid());
      generatedTotal += second.valid().size() + second.dropped().size();
      validTotal += second.valid().size();
      verifiedTotal += secondKept.size();
      ctx.counter("regenerated", 1);
      for (Kept k : secondKept)
        if (chosen.size() < count && !k.valid().keyLengthBias()) chosen.add(k);
      for (Kept k : kept) if (chosen.size() < MIN_VALID && k.valid().keyLengthBias()) chosen.add(k);
    }
    ctx.counter("generated", generatedTotal);
    ctx.counter("valid", validTotal);
    ctx.counter("verified", verifiedTotal);
    if (chosen.size() < MIN_VALID) {
      throw new ApiException(
          ErrorCode.INVALID_OUTPUT,
          "Only " + chosen.size() + " question(s) passed the quality checks, even after one retry.",
          "Try again, or choose another model for quizzes in AI settings.",
          Map.of("valid", chosen.size()));
    }
    ctx.stage("SAVING");
    List<QuizRepository.NewQuestion> questions = new ArrayList<>();
    CitationValidator citations = new CitationValidator(c.evidence(), files(topic.projectId()));
    for (Kept k : chosen.subList(0, Math.min(chosen.size(), count)))
      questions.add(toNew(k, c, citations));
    repository.saveReady(
        quizId,
        ai.configuredModel(TaskType.QUIZ_GENERATION),
        verifier,
        ai.promptVersion(TEMPLATE),
        questions);
    ctx.result("QUIZ", quizId);
    ctx.message(questions.size() + " questions ready");
  }

  /** Default mix (§2): ≥ 2 types, ≥ 1 CODE_READING with anchors, ≤ 2 free-text. */
  static List<String> defaultTypes(int count, boolean anchored, boolean mutation) {
    List<String> base = new ArrayList<>();
    if (anchored) base.add("CODE_READING");
    base.add("MCQ");
    base.add("TRUE_FALSE");
    base.add("EXPLANATION");
    if (mutation) base.add("DEBUGGING");
    else base.add("SHORT_ANSWER");
    while (base.size() < count) base.add(anchored && base.size() % 2 == 0 ? "CODE_READING" : "MCQ");
    return List.copyOf(base.subList(0, count));
  }

  private List<Generated> generateQuestions(TopicContext topic, Context c, List<String> types) {
    Map<String, Object> vars = new LinkedHashMap<>();
    vars.put("level_label", topic.learnerLevel().toLowerCase(Locale.ROOT));
    vars.put("language", "English");
    vars.put("topic_title", PromptText.escape(topic.title()));
    vars.put("question_count", types.size());
    vars.put("types", String.join(", ", types));
    vars.put(
        "difficulty_mix",
        "mostly "
            + topic.difficulty().toLowerCase(Locale.ROOT)
            + ", at most one level easier or harder");
    vars.put(
        "depth_instruction",
        "Match the learner's level: " + topic.learnerLevel().toLowerCase(Locale.ROOT) + ".");
    vars.put("facts_json", c.factsJson());
    vars.put("evidence_blocks", c.evidenceBlocks());
    vars.put(
        "schema_summary",
        "{\"questions\": [one object per question with \"type\", \"difficulty\", \"prompt\", the fields its type requires, \"hint\", \"explanation\", \"concepts\"]}");
    return ai.generateStructured(
            GenerationRequest.ofTemplate(
                TaskType.QUIZ_GENERATION, topic.projectId(), TEMPLATE, vars, false),
            new StructuredOutput<>(SCHEMA, GeneratedQuiz.class))
        .value()
        .questions();
  }

  /** A question that passed blind verification, with the verifier's answer. */
  record Kept(Valid valid, Map<String, Object> verification) {}

  /**
   * §4.3: keep objective questions whose verifier choice equals the key with no issue; free text
   * with no issue.
   */
  List<Kept> verify(TopicContext topic, Context c, List<Valid> valid) {
    if (valid.isEmpty()) return List.of();
    List<Map<String, Object>> shown = new ArrayList<>();
    for (int i = 0; i < valid.size(); i++) {
      Generated q = valid.get(i).q();
      Map<String, Object> m = new LinkedHashMap<>();
      m.put("questionId", "q" + (i + 1));
      m.put("type", q.type());
      m.put("prompt", q.prompt());
      if (q.options() != null) m.put("options", q.options());
      if (q.excerpt() != null)
        m.put(
            "excerpt",
            Map.of(
                "evidence",
                q.excerpt().evidence(),
                "startLine",
                q.excerpt().startLine(),
                "endLine",
                q.excerpt().endLine()));
      shown.add(m);
    }
    Map<String, Object> vars = new LinkedHashMap<>();
    vars.put("question_count", shown.size());
    vars.put("questions_json", assembler.facts(shown));
    vars.put("evidence_blocks", c.evidenceBlocks());
    vars.put(
        "schema_summary",
        "{\"answers\": [{\"questionId\", \"choice\": int|null, \"confidence\": \"high|medium|low\", \"issue\": null|\"AMBIGUOUS\"|\"NOT_ANSWERABLE_FROM_EVIDENCE\"|\"MULTIPLE_CORRECT\"}]}");
    VerifyResult r =
        ai.generateStructured(
                GenerationRequest.ofTemplate(
                    TaskType.QUIZ_VERIFICATION, topic.projectId(), "quiz.verify", vars, false),
                new StructuredOutput<>("quiz-verify", VerifyResult.class))
            .value();
    Map<String, VerifyAnswer> byId = new LinkedHashMap<>();
    for (VerifyAnswer a : r.answers()) byId.putIfAbsent(a.questionId(), a);
    List<Kept> kept = new ArrayList<>();
    for (int i = 0; i < valid.size(); i++) {
      Valid v = valid.get(i);
      VerifyAnswer a = byId.get("q" + (i + 1));
      if (a == null || a.issue() != null) {
        log.info(
            "Quiz question dropped by verification: {} ({})",
            v.q().prompt(),
            a == null ? "no answer" : a.issue());
        continue;
      }
      if (QuizValidator.objective(v.q())) {
        Integer key =
            v.q().type().equals("TRUE_FALSE")
                ? (Boolean.TRUE.equals(v.q().correctBoolean()) ? 1 : 0)
                : v.q().correctIndex();
        if (a.choice() == null || !a.choice().equals(key)) {
          log.info(
              "Quiz question dropped: the verifier chose {} but the key is {} ({})",
              a.choice(),
              key,
              v.q().prompt());
          continue;
        }
      }
      Map<String, Object> snapshot = new LinkedHashMap<>();
      snapshot.put("choice", a.choice());
      snapshot.put("confidence", a.confidence());
      snapshot.put("model", ai.configuredModel(TaskType.QUIZ_VERIFICATION));
      kept.add(new Kept(v, snapshot));
    }
    return kept;
  }

  QuizRepository.NewQuestion toNew(Kept k, Context c, CitationValidator citations) {
    Generated q = k.valid().q();
    Map<String, Object> expected = new LinkedHashMap<>();
    if (q.correctIndex() != null && q.options() != null)
      expected.put("correctIndex", q.correctIndex());
    if (q.type().equals("TRUE_FALSE")) expected.put("boolean", q.correctBoolean());
    if (q.accepted() != null && q.type().equals("SHORT_ANSWER"))
      expected.put("accepted", q.accepted());
    if (q.modelAnswer() != null) expected.put("modelAnswer", q.modelAnswer());
    List<Map<String, Object>> rubric = null;
    if (q.rubric() != null && !QuizValidator.objective(q)) {
      rubric = new ArrayList<>();
      int n = 1;
      for (var r : q.rubric())
        rubric.add(
            Map.of(
                "id",
                "c" + n++,
                "criterion",
                r.criterion(),
                "weight",
                r.weight(),
                "critical",
                r.critical()));
    }
    EvidenceBlock block = k.valid().excerptBlock();
    Map<String, Object> mutation = null;
    if (q.type().equals("DEBUGGING") && q.excerpt() != null) {
      for (MutationFact m : c.mutations()) {
        if (m.line() >= q.excerpt().startLine() && m.line() <= q.excerpt().endLine()) {
          mutation =
              Map.of(
                  "operator",
                  m.operator(),
                  "line",
                  m.line(),
                  "before",
                  m.before(),
                  "after",
                  m.after(),
                  "description",
                  m.description());
          break;
        }
      }
    }
    List<QuizRepository.Ref> refs = new ArrayList<>();
    if (block != null && q.excerpt() != null)
      refs.add(
          new QuizRepository.Ref(block.fileId(), q.excerpt().startLine(), q.excerpt().endLine()));
    // Grounding: [E#] in the explanation become checked {{cite:…}} markers; the rest is dropped.
    var validated = citations.validate(q.explanation().strip());
    for (var cite : validated.citations())
      if (refs.stream()
          .noneMatch(r ->
              r.fileId().equals(cite.fileId())
                  && r.startLine() == cite.startLine()
                  && r.endLine() == cite.endLine()))
        refs.add(new QuizRepository.Ref(cite.fileId(), cite.startLine(), cite.endLine()));
    return new QuizRepository.NewQuestion(
        q.type(),
        q.difficulty().toUpperCase(Locale.ROOT),
        q.prompt().strip(),
        QuizValidator.objective(q) && !q.type().equals("TRUE_FALSE") ? q.options() : null,
        expected,
        rubric,
        k.valid().hint(),
        clip(validated.text().strip(), 1500),
        block == null ? null : block.fileId(),
        q.excerpt() == null ? null : q.excerpt().startLine(),
        q.excerpt() == null ? null : q.excerpt().endLine(),
        mutation,
        k.verification(),
        k.valid().concepts(),
        refs);
  }

  // ---------------------------------------------------------------------------------- context

  Context context(TopicContext topic) {
    List<Candidate> candidates = new ArrayList<>();
    for (Topics.Anchor a : topic.anchors()) {
      if (!a.valid() || candidates.size() >= 3) continue;
      EvidenceBlock b =
          block(
              topic.projectId(),
              a.fileId(),
              a.startLine(),
              Math.min(a.endLine(), a.startLine() + 60),
              "ANCHOR",
              a.symbol(),
              "anchor");
      if (b != null) candidates.add(new Candidate(b, 0, 0.6));
    }
    try {
      int added = 0;
      for (Retrieval.Chunk chunk :
          retrieval
              .retrieve(
                  topic.projectId(),
                  topic.title() + " " + String.join(" ", topic.conceptLabels()),
                  6)
              .chunks()) {
        if (added >= 3) break;
        EvidenceBlock b =
            block(
                topic.projectId(),
                chunk.fileId(),
                chunk.startLine(),
                chunk.endLine(),
                "CHUNK",
                chunk.symbolName(),
                "search");
        if (b != null
            && candidates.stream()
                .noneMatch(x ->
                    x.block().fileId().equals(b.fileId())
                        && b.startLine() >= x.block().startLine()
                        && b.endLine() <= x.block().endLine())) {
          candidates.add(new Candidate(b, 3, 1.0));
          added++;
        }
      }
    } catch (ApiException e) {
      if (e.code() != ErrorCode.PROJECT_NOT_READY) throw e;
    }
    var packed = assembler.pack(candidates, EVIDENCE_BUDGET);
    List<EvidenceBlock> blocks = new ArrayList<>();
    Map<String, EvidenceBlock> byId = new LinkedHashMap<>();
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
      byId.put(r.id(), r);
    }
    List<MutationFact> facts = new ArrayList<>();
    for (EvidenceBlock b : blocks) {
      if (!b.retrievedVia().equals("anchor") || facts.size() >= 3) continue;
      try {
        String source = assembler.maskedText(topic.projectId(), b.fileId());
        if (source == null) continue;
        for (Mutations.Mutation m :
            mutations.candidates(b.path(), source, b.startLine(), b.endLine())) {
          if (facts.size() >= 3) break;
          facts.add(
              new MutationFact(
                  "M" + (facts.size() + 1),
                  b.id(),
                  m.operator(),
                  m.line(),
                  m.before().strip(),
                  m.after().strip(),
                  m.description()));
        }
      } catch (SensitiveContentException e) {
        // never parse sensitive files
      }
    }
    Map<String, Object> f = new LinkedHashMap<>();
    f.put("topic", topic.title());
    f.put("objectives", topic.objectives());
    f.put("concepts", conceptKeys(topic));
    f.put("difficulty", topic.difficulty().toLowerCase(Locale.ROOT));
    if (!facts.isEmpty()) f.put("mutation", facts);
    StringBuilder rendered = new StringBuilder();
    for (EvidenceBlock b : blocks) {
      if (rendered.length() > 0) rendered.append("\n\n");
      rendered.append(b.render());
    }
    return new Context(topic, blocks, byId, assembler.facts(f), rendered.toString(), facts);
  }

  private static List<String> conceptKeys(TopicContext topic) {
    return topic.conceptKeys();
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
      return null;
    }
  }

  private Function<String, CitationValidator.@Nullable FileRef> files(UUID projectId) {
    Map<String, CitationValidator.FileRef> byPath = new LinkedHashMap<>();
    for (InventoryFile f : projects.inventory(projectId)) {
      int lines = f.lineCount() != null ? f.lineCount() : f.loc() != null ? f.loc() : 0;
      byPath.put(
          f.path(),
          new CitationValidator.FileRef(
              f.id(), f.path(), lines, !f.sensitive() && !f.ignored() && !f.binary()));
    }
    return byPath::get;
  }

  private static String clip(String s, int max) {
    return s.length() <= max ? s : s.substring(0, max);
  }

  JsonMapper json() {
    return json;
  }
}
