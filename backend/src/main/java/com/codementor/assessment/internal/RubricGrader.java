package com.codementor.assessment.internal;

import com.codementor.ai.AiGateway;
import com.codementor.ai.GenerationRequest;
import com.codementor.ai.StructuredOutput;
import com.codementor.ai.StructuredResult;
import com.codementor.ai.TaskType;
import com.codementor.assessment.internal.GradingRules.Aggregate;
import com.codementor.assessment.internal.GradingRules.Judgement;
import com.codementor.assessment.internal.GradingRules.RubricCriterion;
import com.codementor.assessment.internal.QuizRepository.QuestionRow;
import com.codementor.assessment.internal.QuizRepository.RefRow;
import com.codementor.grounding.ContextAssembler;
import com.codementor.grounding.ContextAssembler.SensitiveContentException;
import com.codementor.grounding.EvidenceBlock;
import com.codementor.grounding.PromptText;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * LLM rubric grading of one free-text answer (ASSESSMENT_ENGINE.md §5.1–5.4; FR-096): the model
 * judges each criterion; this class validates the judgements, computes the score, and takes one
 * second opinion with a different seed when the result is borderline.
 */
@Component
class RubricGrader {

  static final String TEMPLATE = "grading.rubric";
  static final int SECOND_OPINION_SEED = 4242;

  /** Model output (grading.schema.json). */
  record Criterion(String id, String judgement, String reason, @Nullable String quote) {}

  record Feedback(
      String didWell, String improve, String keyIdea, @Nullable List<String> evidence) {}

  record Output(List<Criterion> criteria, Feedback feedback, @Nullable String misconception) {}

  /** One validated grading run. */
  record Run(
      String model,
      @Nullable Integer seed,
      List<Judgement> judgements,
      Aggregate aggregate,
      Map<String, Object> feedback,
      @Nullable String misconception) {}

  /** The grade: the runs taken (1 or 2), the final score and confidence. */
  record Grade(List<Run> runs, double score, String confidence) {}

  private final AiGateway ai;
  private final ContextAssembler assembler;
  private final JsonMapper json;

  RubricGrader(AiGateway ai, ContextAssembler assembler, JsonMapper json) {
    this.ai = ai;
    this.assembler = assembler;
    this.json = json;
  }

  List<RubricCriterion> rubric(QuestionRow q) {
    if (q.rubricJson() == null) return List.of();
    return json.readValue(q.rubricJson(), new TypeReference<List<RubricCriterion>>() {});
  }

  /**
   * Grades an answer. Throws {@code ApiException} (AI_UNAVAILABLE, INVALID_OUTPUT, …) when no valid
   * grade could be produced; the caller then leaves the answer PENDING (§5.6).
   */
  Grade grade(UUID projectId, QuestionRow q, List<RefRow> refs, String answer) {
    return grade(projectId, q, refs, answer, null);
  }

  /**
   * As above with the first run's seed set ({@code null} keeps the route's seed). Used by the
   * DS-GRD re-grade consistency check (AI_EVALUATION §3).
   */
  Grade grade(
      UUID projectId, QuestionRow q, List<RefRow> refs, String answer, @Nullable Integer seed) {
    List<RubricCriterion> rubric = rubric(q);
    List<EvidenceBlock> evidence = evidence(projectId, refs);
    String modelAnswer = modelAnswer(q);
    String truncated =
        answer.length() > GradingRules.MAX_ANSWER_CHARS
            ? answer.substring(0, GradingRules.MAX_ANSWER_CHARS)
            : answer;
    GenerationRequest base = request(projectId, q, rubric, evidence, modelAnswer, truncated);
    GenerationRequest request = seed == null ? base : base.withSeed(seed);
    Run first = run(request, rubric, evidence, truncated, null);
    boolean borderline =
        GradingRules.borderline(rubric, first.judgements(), first.aggregate().raw());
    boolean unusual = GradingRules.unusualLength(truncated, modelAnswer);
    if (!borderline) {
      return new Grade(
          List.of(first),
          first.aggregate().score(),
          GradingRules.confidence(false, first.aggregate().score(), null, unusual));
    }
    Run second =
        run(base.withSeed(SECOND_OPINION_SEED), rubric, evidence, truncated, SECOND_OPINION_SEED);
    double a = first.aggregate().score();
    double b = second.aggregate().score();
    // Disagreement keeps the lower score, labelled uncertain (LOW).
    return new Grade(
        List.of(first, second), Math.min(a, b), GradingRules.confidence(true, a, b, unusual));
  }

  private Run run(
      GenerationRequest request,
      List<RubricCriterion> rubric,
      List<EvidenceBlock> evidence,
      String answer,
      @Nullable Integer seed) {
    StructuredResult<Output> r =
        ai.generateStructured(request, new StructuredOutput<>("grading", Output.class));
    Output o = r.value();
    List<Judgement> judgements = new ArrayList<>();
    for (Criterion c : o.criteria()) {
      // A quote that isn't in the answer is dropped (§5.2).
      String quote = c.quote() != null && answer.contains(c.quote()) ? c.quote() : null;
      judgements.add(new Judgement(c.id(), c.judgement(), c.reason(), quote));
    }
    if (!GradingRules.complete(rubric, judgements)) {
      throw new com.codementor.shared.ApiException(
          com.codementor.shared.ErrorCode.INVALID_OUTPUT,
          "The evaluation didn't judge every rubric criterion exactly once.",
          "Try evaluating again.");
    }
    Set<String> ids = evidence.stream().map(EvidenceBlock::id).collect(Collectors.toSet());
    Map<String, Object> feedback = new LinkedHashMap<>();
    feedback.put("didWell", o.feedback().didWell());
    feedback.put("improve", o.feedback().improve());
    feedback.put("keyIdea", o.feedback().keyIdea());
    List<String> cited = new ArrayList<>();
    if (o.feedback().evidence() != null)
      for (String e : o.feedback().evidence())
        if (ids.contains(e) && !cited.contains(e)) cited.add(e);
    feedback.put("evidence", cited);
    String misconception =
        o.misconception() == null || o.misconception().isBlank() ? null : o.misconception().strip();
    return new Run(
        r.generation().model(),
        seed,
        judgements,
        GradingRules.aggregate(rubric, judgements),
        feedback,
        misconception);
  }

  private GenerationRequest request(
      UUID projectId,
      QuestionRow q,
      List<RubricCriterion> rubric,
      List<EvidenceBlock> evidence,
      String modelAnswer,
      String answer) {
    List<Map<String, Object>> shownRubric = new ArrayList<>();
    for (RubricCriterion c : rubric)
      shownRubric.add(
          Map.of(
              "id",
              c.id(),
              "criterion",
              c.criterion(),
              "weight",
              c.weight(),
              "critical",
              c.critical()));
    Map<String, Object> vars = new LinkedHashMap<>();
    vars.put("question", assembler.facts(q.prompt()));
    vars.put("rubric_json", assembler.facts(shownRubric));
    vars.put("model_answer", assembler.facts(modelAnswer));
    vars.put(
        "mutation",
        q.mutationJson() == null ? "null" : assembler.facts(json.readTree(q.mutationJson())));
    StringBuilder blocks = new StringBuilder();
    for (EvidenceBlock b : evidence) {
      if (blocks.length() > 0) blocks.append("\n\n");
      blocks.append(b.render());
    }
    vars.put("evidence_blocks", blocks.toString());
    vars.put("learner_answer", PromptText.escape(answer));
    vars.put(
        "schema_summary",
        "{\"criteria\": [{\"id\", \"judgement\": \"MET|PARTIAL|NOT_MET\", \"reason\", \"quote\"?}], \"feedback\": {\"didWell\", \"improve\", \"keyIdea\", \"evidence\": [\"E1\"]}, \"misconception\": string|null}");
    return GenerationRequest.ofTemplate(
        TaskType.ANSWER_EVALUATION, projectId, TEMPLATE, vars, false);
  }

  /**
   * Evidence for grading: the question's references, numbered E1… (also used to show feedback
   * citations).
   */
  List<EvidenceBlock> evidence(UUID projectId, List<RefRow> refs) {
    List<EvidenceBlock> out = new ArrayList<>();
    for (RefRow r : refs) {
      if (out.size() >= 3) break;
      try {
        EvidenceBlock b =
            assembler.evidence(
                projectId,
                r.fileId(),
                r.startLine(),
                r.endLine(),
                "E" + (out.size() + 1),
                "ANCHOR",
                null,
                "anchor");
        if (b != null) out.add(b);
      } catch (SensitiveContentException e) {
        // never send sensitive content
      }
    }
    return out;
  }

  String modelAnswer(QuestionRow q) {
    var node = json.readTree(q.expectedAnswerJson());
    return node.has("modelAnswer") ? node.get("modelAnswer").asString() : "";
  }
}
