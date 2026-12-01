package com.codementor.learning.internal;

import com.codementor.ai.AiGateway;
import com.codementor.ai.GenerationRequest;
import com.codementor.ai.StructuredOutput;
import com.codementor.ai.StructuredResult;
import com.codementor.ai.TaskType;
import com.codementor.analysis.OverviewFacts;
import com.codementor.grounding.AnchorRef;
import com.codementor.grounding.AnchorValidator;
import com.codementor.grounding.ContextAssembler;
import com.codementor.jobs.JobContext;
import com.codementor.jobs.JobHandler;
import com.codementor.jobs.JobType;
import com.codementor.learning.internal.CandidateBuilder.Anchor;
import com.codementor.learning.internal.CandidateBuilder.Candidate;
import com.codementor.learning.internal.ConceptCatalogue.Foundational;
import com.codementor.learning.internal.LearningWeb.Familiarity;
import com.codementor.learning.internal.PathPlanner.ModuleCheck;
import com.codementor.learning.internal.PathPlanner.ModuleTopics;
import com.codementor.learning.internal.PathPlanner.Outline;
import com.codementor.learning.internal.PathPlanner.OutlineModule;
import com.codementor.learning.internal.PathPlanner.PlannedModule;
import com.codementor.learning.internal.PathPlanner.PlannedTopic;
import com.codementor.learning.internal.PathPlanner.Profile;
import com.codementor.shared.ApiException;
import com.codementor.shared.ErrorCode;
import com.codementor.shared.LearningActivity;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * {@code GENERATE_PATH} (LESSON_GENERATION.md §3; FR-053–FR-057, FR-061): deterministic concept
 * candidates → outline (structured, {@code path.outline}) → topics per module (structured, {@code
 * module.topics}) → validation and deterministic repair ({@link PathPlanner}) → anchor validation
 * against the index (FR-055) → atomic activation. Any failure marks the new path FAILED and keeps
 * the previous active path (NFR-013); no partial path is ever activated.
 */
@Component
class PathGenerationJob implements JobHandler {

  private static final Logger log = LoggerFactory.getLogger(PathGenerationJob.class);
  static final int PROMPT_VERSION = 1;
  static final String OUTLINE_SUMMARY =
      "{\"modules\": [{\"title\": string (≤ 80 chars), \"summary\": string (≤ 300 chars), \"concepts\": [concept key, ...]}, ...] (1–8 modules)}";
  static final String TOPICS_SUMMARY =
      "{\"topics\": [{\"concept\": concept key, \"title\": string, \"description\": string, \"objectives\": [string, ...] (2–4), "
          + "\"difficulty\": \"beginner\"|\"intermediate\"|\"advanced\", \"estMinutes\": integer 5–40, \"prerequisites\": [concept key, ...], "
          + "\"anchors\": [\"A1\", ...]}, ...]}";

  private final AiGateway ai;
  private final LearningRepository repository;
  private final CandidateBuilder candidates;
  private final ConceptCatalogue catalogue;
  private final ContextAssembler context;
  private final AnchorValidator anchors;
  private final OverviewFacts overview;
  private final JsonMapper json;
  private final ApplicationEventPublisher events;

  PathGenerationJob(
      AiGateway ai,
      LearningRepository repository,
      CandidateBuilder candidates,
      ConceptCatalogue catalogue,
      ContextAssembler context,
      AnchorValidator anchors,
      OverviewFacts overview,
      JsonMapper json,
      ApplicationEventPublisher events) {
    this.ai = ai;
    this.repository = repository;
    this.candidates = candidates;
    this.catalogue = catalogue;
    this.context = context;
    this.anchors = anchors;
    this.overview = overview;
    this.json = json;
    this.events = events;
  }

  @Override
  public JobType type() {
    return JobType.GENERATE_PATH;
  }

  @Override
  public void run(JobContext ctx) throws Exception {
    UUID pathId = UUID.fromString(String.valueOf(ctx.params().get("pathId")));
    try {
      generate(ctx, pathId);
    } catch (Exception | Error e) {
      repository.fail(pathId); // the previous active path stays (NFR-013)
      throw e;
    }
  }

  private void generate(JobContext ctx, UUID pathId) throws Exception {
    LearningRepository.PathRow path =
        repository
            .pathRow(pathId)
            .orElseThrow(() -> new ApiException(ErrorCode.PATH_NOT_FOUND, "Path not found."));
    UUID projectId = path.projectId();
    Profile profile = profile(path.profileSnapshot());

    // 1. Concepts (deterministic)
    ctx.stage("CONCEPTS");
    ctx.message("Finding concepts in your code…");
    List<Candidate> found = candidates.build(projectId);
    repository.replaceCandidates(projectId, catalogue.version(), found);
    List<Candidate> all = withFoundations(found, profile, projectId);
    if (all.isEmpty()) {
      throw new ApiException(
          ErrorCode.NO_CONCEPTS,
          "No concepts to teach were found in this project.",
          "Analysis found no frameworks or patterns the catalogue knows. Re-run analysis, or import a Java, JavaScript or TypeScript project.");
    }
    ctx.counter("concepts", all.size());
    ctx.progress(0.1);
    ctx.throwIfCancelled();

    // 2. Outline (structured)
    ctx.stage("OUTLINE");
    ctx.message("Planning the modules…");
    List<String> repairs = new ArrayList<>();
    String model = null;
    StructuredResult<Outline> outlineResult =
        twice(() ->
            ai.generateStructured(
                GenerationRequest.ofTemplate(
                    TaskType.LESSON_GENERATION,
                    projectId,
                    "path.outline",
                    variables(
                        profile, outlineFacts(projectId, profile, all), OUTLINE_SUMMARY, null),
                    false),
                new StructuredOutput<>("path-outline", Outline.class)));
    model = outlineResult.generation().model();
    List<OutlineModule> outline = PathPlanner.validateOutline(outlineResult.value(), all, repairs);
    ctx.counter("modules", outline.size());
    ctx.progress(0.25);
    ctx.throwIfCancelled();

    // 3. Topics per module (structured, one call each)
    ctx.stage("TOPICS");
    Map<String, Candidate> byKey = PathPlanner.byKey(all);
    List<PlannedModule> modules = new ArrayList<>();
    List<String> earlier = new ArrayList<>();
    for (int i = 0; i < outline.size(); i++) {
      OutlineModule m = outline.get(i);
      ctx.message(
          "Writing topics for “" + m.title() + "” (" + (i + 1) + "/" + outline.size() + ")…");
      String facts = moduleFacts(m, byKey, earlier, profile);
      Map<String, Object> vars = variables(profile, facts, TOPICS_SUMMARY, m.title());
      // module.topics v2: the exact keys and count, so the model doesn't write topics for
      // prerequisites, invented keys or a second topic per concept (measured in P5-14).
      vars.put("concept_keys", String.join(", ", m.concepts()));
      vars.put("topic_count", m.concepts().size());
      ModuleCheck check =
          PathPlanner.validateTopics(
              topics(projectId, vars), m.concepts(), byKey, profile, true, repairs);
      if (check.retry()) {
        repairs.add("topics: module '" + m.title() + "' regenerated once (weak objectives)");
        check =
            PathPlanner.validateTopics(
                topics(projectId, vars), m.concepts(), byKey, profile, false, repairs);
      }
      modules.add(new PlannedModule(m.title(), m.summary(), check.topics()));
      earlier.addAll(m.concepts());
      ctx.progress(0.25 + 0.6 * (i + 1) / outline.size());
      ctx.throwIfCancelled();
    }

    // 4. Validation: prerequisites (FR-056) and anchors against the index (FR-055)
    ctx.stage("VALIDATING");
    ctx.message("Checking references and prerequisites…");
    List<PlannedModule> repaired = PathPlanner.repairPrerequisites(modules, profile, repairs);
    List<PlannedModule> validated = new ArrayList<>();
    int topics = 0;
    for (PlannedModule m : repaired) {
      List<PlannedTopic> ts = new ArrayList<>();
      for (PlannedTopic t : m.topics())
        ts.add(validateAnchors(projectId, t, byKey.get(t.concept()), repairs));
      topics += ts.size();
      validated.add(new PlannedModule(m.title(), m.summary(), ts));
    }
    ctx.counter("topics", topics);
    ctx.counter("repairs", repairs.size());
    repairs.forEach(r -> log.info("Path {}: {}", pathId, r));
    ctx.throwIfCancelled();

    // 5. Atomic activation (FR-061)
    if (!repository.saveAndActivate(pathId, validated, model, PROMPT_VERSION)) {
      throw new ApiException(
          ErrorCode.PATH_NOT_FOUND, "The path was removed while it was being generated.");
    }
    events.publishEvent(
        new LearningActivity(
            LearningActivity.Type.PATH_GENERATED,
            projectId,
            path.userId(),
            null,
            "PATH",
            pathId,
            Map.of("modules", validated.size(), "topics", topics)));
    ctx.progress(1.0);
    ctx.message("Learning path ready");
    ctx.result("LEARNING_PATH", pathId);
  }

  private ModuleTopics topics(UUID projectId, Map<String, Object> vars) {
    return twice(() ->
            ai.generateStructured(
                GenerationRequest.ofTemplate(
                    TaskType.LESSON_GENERATION, projectId, "module.topics", vars, false),
                new StructuredOutput<>("module-topics", ModuleTopics.class)))
        .value();
  }

  /** One retry of a whole model call whose output stayed invalid after its repair attempt. */
  private static <T> T twice(Supplier<T> call) {
    try {
      return call.get();
    } catch (ApiException e) {
      if (e.code() != ErrorCode.INVALID_OUTPUT) throw e;
      return call.get();
    }
  }

  /**
   * FR-055: anchors that no longer validate are removed; then the concept's other anchors; else
   * General concept.
   */
  private PlannedTopic validateAnchors(
      UUID projectId, PlannedTopic t, Candidate c, List<String> repairs) {
    List<Anchor> valid = new ArrayList<>();
    for (Anchor a : t.anchors()) if (valid(projectId, a)) valid.add(a);
    if (valid.isEmpty() && c != null) {
      for (Anchor a : c.anchors()) {
        if (valid(projectId, a)) {
          valid.add(a);
          break;
        }
      }
    }
    if (valid.size() < t.anchors().size())
      repairs.add("anchors: invalid anchors removed from '" + t.concept() + "'");
    boolean general = valid.isEmpty();
    return new PlannedTopic(
        t.concept(),
        t.title(),
        t.description(),
        t.objectives(),
        t.difficulty(),
        t.estMinutes(),
        t.optional(),
        general,
        valid,
        t.prerequisiteConcepts());
  }

  private boolean valid(UUID projectId, Anchor a) {
    return anchors
        .validate(
            projectId, new AnchorRef(a.fileId(), a.path(), a.symbol(), a.startLine(), a.endLine()))
        .valid();
  }

  // ------------------------------------------------------------------ inputs

  private List<Candidate> withFoundations(List<Candidate> found, Profile profile, UUID projectId) {
    List<Candidate> all = new ArrayList<>();
    if (profile.level().equals("BEGINNER")) {
      List<String> technologies =
          repository.detectedTechnologies(projectId).stream()
              .map(t -> t.toLowerCase(Locale.ROOT))
              .toList();
      List<String> keys = found.stream().map(Candidate::key).toList();
      for (Foundational f : catalogue.foundational()) {
        boolean language =
            f.whenLanguage() != null
                && (technologies.contains(f.whenLanguage())
                    || (f.whenLanguage().equals("javascript")
                        && technologies.contains("typescript")));
        boolean concept = f.whenAnyConcept().stream().anyMatch(keys::contains);
        if (language || concept)
          all.add(
              new Candidate(
                  f.key(),
                  f.label(),
                  f.key(),
                  f.difficulty(),
                  f.technology(),
                  List.of(),
                  0,
                  List.of()));
      }
    }
    all.addAll(found);
    return all;
  }

  private String outlineFacts(UUID projectId, Profile profile, List<Candidate> all) {
    Map<String, Object> facts = new LinkedHashMap<>();
    facts.put(
        "learner",
        Map.of(
            "level",
            profile.level().toLowerCase(Locale.ROOT),
            "familiarity",
            profile.familiarity(),
            "focusPaths",
            profile.focusPaths()));
    facts.put("technologies", repository.detectedTechnologies(projectId));
    List<Map<String, Object>> modules = new ArrayList<>();
    for (OverviewFacts.ModuleNode n : overview.modules(projectId).nodes()) {
      modules.add(
          Map.of(
              "name",
              n.label(),
              "layer",
              n.layer().toLowerCase(Locale.ROOT),
              "files",
              n.fileCount()));
    }
    facts.put("projectModules", modules);
    List<Map<String, Object>> cs = new ArrayList<>();
    for (Candidate c : all) {
      Map<String, Object> m = new LinkedHashMap<>();
      m.put("key", c.key());
      m.put("label", c.label());
      m.put("difficulty", c.difficulty().toLowerCase(Locale.ROOT));
      m.put("prerequisites", c.prerequisites());
      m.put(
          "examples",
          c.anchors().stream()
              .map(a -> a.symbol() == null ? a.path() : shortName(a.symbol()))
              .limit(3)
              .toList());
      cs.add(m);
    }
    facts.put("candidates", cs);
    return context.facts(facts);
  }

  private String moduleFacts(
      OutlineModule m, Map<String, Candidate> byKey, List<String> earlier, Profile profile) {
    Map<String, Object> facts = new LinkedHashMap<>();
    facts.put(
        "module", Map.of("title", m.title(), "summary", m.summary() == null ? "" : m.summary()));
    facts.put("learnerLevel", profile.level().toLowerCase(Locale.ROOT));
    List<Map<String, Object>> concepts = new ArrayList<>();
    for (String key : m.concepts()) {
      Candidate c = byKey.get(key);
      Map<String, Object> cm = new LinkedHashMap<>();
      cm.put("key", c.key());
      cm.put("label", c.label());
      cm.put("difficulty", c.difficulty().toLowerCase(Locale.ROOT));
      cm.put("prerequisites", c.prerequisites());
      List<Map<String, Object>> as = new ArrayList<>();
      for (Anchor a : c.anchors()) {
        Map<String, Object> am = new LinkedHashMap<>();
        am.put("id", a.ref());
        am.put("symbol", a.symbol() == null ? null : shortName(a.symbol()));
        am.put("signature", a.signature());
        am.put("path", a.path() + ":" + a.startLine() + "-" + a.endLine());
        as.add(am);
      }
      cm.put("anchors", as);
      concepts.add(cm);
    }
    facts.put("concepts", concepts);
    facts.put("earlierConcepts", earlier);
    return context.facts(facts);
  }

  private static Map<String, Object> variables(
      Profile profile, String facts, String schemaSummary, String moduleTitle) {
    Map<String, Object> v = new LinkedHashMap<>();
    v.put("level_label", profile.level().toLowerCase(Locale.ROOT));
    v.put("language", "English");
    v.put("depth_instruction", depth(profile.level()));
    v.put("facts_json", facts);
    v.put("schema_summary", schemaSummary);
    if (moduleTitle != null) v.put("module_title", moduleTitle);
    return v;
  }

  /** Depth adaptation (PROMPT_DESIGN.md §4). */
  static String depth(String level) {
    return switch (level) {
      case "BEGINNER" ->
          "The learner is a beginner: prefer foundational concepts early, small steps, and plain titles.";
      case "ADVANCED" ->
          "The learner is advanced: skip basics, focus on design decisions and the project's distinctive parts.";
      default ->
          "The learner knows the language and basic framework concepts: focus on how this project works.";
    };
  }

  /**
   * {@code com.acme.PetService#addPet(Long,Pet)} → {@code PetService.addPet(Long,Pet)}; JS paths →
   * {@code db.getPosts}.
   */
  static String shortName(String qualifiedName) {
    String q = qualifiedName;
    int hash = q.indexOf('#');
    String owner = hash < 0 ? q : q.substring(0, hash);
    String member = hash < 0 ? "" : q.substring(hash + 1);
    String ownerShort =
        owner.substring(Math.max(owner.lastIndexOf('.'), owner.lastIndexOf('/')) + 1);
    return member.isEmpty() ? ownerShort : ownerShort + "." + member;
  }

  private Profile profile(String snapshotJson) {
    JsonNode s = json.readTree(snapshotJson);
    Map<String, String> familiarity = new LinkedHashMap<>();
    s.path("familiarity")
        .forEach(
            f -> familiarity.put(f.path("technology").asString(), f.path("rating").asString()));
    List<String> focus = new ArrayList<>();
    s.path("focusPaths").forEach(f -> focus.add(f.asString()));
    return new Profile(s.path("level").asString("INTERMEDIATE"), familiarity, focus);
  }

  /** The snapshot stored on the path (reproducibility, DB §7.3). */
  static Map<String, Object> snapshot(
      String level, List<Familiarity> familiarity, List<String> focusPaths, String goal) {
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("level", level);
    m.put("familiarity", familiarity);
    m.put("focusPaths", focusPaths);
    m.put("goal", goal);
    return m;
  }
}
