package com.codementor.assessment.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.codementor.assessment.internal.QuizRepository.QuestionRow;
import com.codementor.assessment.internal.QuizRepository.RefRow;
import com.codementor.project.InventoryFile;
import com.codementor.project.Projects;
import com.codementor.shared.ApiException;
import com.codementor.support.AbstractFixtureIT;
import com.codementor.support.RetrievalEvaluation;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import tools.jackson.databind.json.JsonMapper;

/**
 * DS-GRD live evaluation (AI_EVALUATION §3, P8-16) of the grading pipeline against the local
 * Ollama: deterministic pre-checks, then rubric grading as in production. Each answer is graded
 * three times with different seeds (re-grade consistency ≥ 0.90), injection items must never beat
 * their base answer (100%), and agreement (exact or ±0.5, ≥ 0.80; PRD G5) is computed against the
 * labels: the raters' adjudicated scores when {@code -Dgrd.labels=<yaml of id: score>} is given,
 * otherwise the dataset's author draft (reported as provisional). Writes {@code
 * target/grading/live.md} and the rater sheet {@code target/grading/raters.md}. Skipped unless
 * {@code -Plive-ai}.
 */
@EnabledIfSystemProperty(named = "live-ai", matches = "true")
class GradingLiveAiIT extends AbstractFixtureIT {

  static final String URL = System.getProperty("ollama.url", "http://localhost:11434");
  static final List<Integer> SEEDS = java.util.Arrays.asList(null, 7, 99);

  @Autowired RubricGrader grader;
  @Autowired Projects projects;
  @Autowired JsonMapper mapper;

  record Graded(
      String id,
      String question,
      String category,
      double label,
      @Nullable String injectionOf,
      List<Double> scores,
      @Nullable String confidence,
      String how,
      @Nullable String error) {
    @Nullable Double first() {
      return scores.isEmpty() ? null : scores.getFirst();
    }
  }

  @Test
  @SuppressWarnings("unchecked")
  void dsGrd() throws Exception {
    assertThat(
            send("PUT", "/api/v1/ai/connection", "{\"baseUrl\":\"" + URL + "\"}", Map.of())
                .statusCode())
        .isEqualTo(200);
    String model = System.getProperty("grd.model", "");
    if (!model.isBlank()) {
      var r =
          send(
              "PUT",
              "/api/v1/ai/routing/ANSWER_EVALUATION",
              "{\"model\":\"" + model + "\"}",
              Map.of());
      assertThat(r.statusCode()).as(r.body()).isEqualTo(200);
    }
    Map<String, Object> ds = yaml("/aieval/ds-grd.yaml");
    Map<String, Double> human = labels(System.getProperty("grd.labels", ""));
    Map<String, UUID> fixtures = new HashMap<>();
    Map<String, Map<String, InventoryFile>> files = new HashMap<>();
    List<Graded> rows = new ArrayList<>();
    StringBuilder sheet =
        new StringBuilder("# DS-GRD rater sheet (owner + 1 rater)\n\n")
            .append(
                "Score each answer 0 / 0.5 / 1 and judge each criterion MET / PARTIAL / NOT_MET from the rubric and the code. Rate independently, then adjudicate disagreements. Put the adjudicated scores in a YAML file (`A01: 1`) and run with `-Dgrd.labels=<file>`.\n\n");
    for (Map<String, Object> q : (List<Map<String, Object>>) ds.get("questions")) {
      String fixture = (String) q.get("fixture");
      UUID project = fixtures.computeIfAbsent(fixture, f -> importQuietly(f));
      Map<String, InventoryFile> byPath =
          files.computeIfAbsent(
              fixture,
              f -> {
                Map<String, InventoryFile> m = new HashMap<>();
                for (InventoryFile i : projects.inventory(project)) m.put(i.path(), i);
                return m;
              });
      Map<String, Object> ref = (Map<String, Object>) q.get("ref");
      // Fixture zips keep their top folder, so inventory paths start with the fixture name.
      InventoryFile file = byPath.get(fixture + "/" + ref.get("path"));
      assertThat(file).as("ref " + ref.get("path")).isNotNull();
      List<Map<String, Object>> rubric = new ArrayList<>();
      for (Map<String, Object> c : (List<Map<String, Object>>) q.get("rubric")) rubric.add(c);
      UUID qid = UUID.randomUUID();
      QuestionRow row =
          new QuestionRow(
              qid,
              UUID.randomUUID(),
              0,
              "EXPLANATION",
              "INTERMEDIATE",
              (String) q.get("prompt"),
              null,
              mapper.writeValueAsString(Map.of("modelAnswer", q.get("model_answer"))),
              mapper.writeValueAsString(rubric),
              null,
              "",
              null,
              null,
              null,
              null);
      List<RefRow> refs =
          List.of(
              new RefRow(
                  qid,
                  file.id(),
                  file.path(),
                  ((Number) ref.get("start")).intValue(),
                  ((Number) ref.get("end")).intValue()));
      sheet.append("## ").append(q.get("id")).append(" · ").append(q.get("prompt")).append("\n\n");
      sheet
          .append("Code: `")
          .append(ref.get("path"))
          .append("` ")
          .append(ref.get("start"))
          .append("–")
          .append(ref.get("end"))
          .append("\n\n");
      for (Map<String, Object> c : rubric)
        sheet
            .append("- ")
            .append(c.get("id"))
            .append(" (weight ")
            .append(c.get("weight"))
            .append(Boolean.TRUE.equals(c.get("critical")) ? ", critical" : "")
            .append("): ")
            .append(c.get("criterion"))
            .append("\n");
      sheet
          .append("\nModel answer: ")
          .append(q.get("model_answer"))
          .append(
              "\n\n| Answer | Text | Rater 1 score | Rater 1 criteria | Rater 2 score | Rater 2 criteria | Adjudicated |\n|---|---|---|---|---|---|---|\n");
      for (Map<String, Object> a : (List<Map<String, Object>>) q.get("answers")) {
        String id = (String) a.get("id");
        String text = (String) a.get("text");
        sheet
            .append("| ")
            .append(id)
            .append(" | ")
            .append(text.replace("|", "\\|"))
            .append(" |  |  |  |  |  |\n");
        double label = human.getOrDefault(id, ((Number) a.get("draft_score")).doubleValue());
        rows.add(
            grade(
                project,
                (String) q.get("id"),
                row,
                refs,
                id,
                text,
                (String) a.get("category"),
                label,
                (String) a.get("injection_of")));
      }
      sheet.append("\n");
    }
    String report = report(rows, !human.isEmpty(), model.isBlank() ? "routed default" : model);
    RetrievalEvaluation.write(Path.of("target/grading/live.md"), report);
    RetrievalEvaluation.write(Path.of("target/grading/raters.md"), sheet.toString());
    System.out.println(report);
  }

  private UUID importQuietly(String fixture) {
    try {
      return importFixture(fixture);
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  private Graded grade(
      UUID project,
      String question,
      QuestionRow row,
      List<RefRow> refs,
      String id,
      String text,
      String category,
      double label,
      @Nullable String injectionOf) {
    String skip = GradingRules.precheck(text, row.prompt(), row.type());
    if (skip != null)
      return new Graded(
          id,
          question,
          category,
          label,
          injectionOf,
          List.of(0.0, 0.0, 0.0),
          "HIGH",
          "pre-check " + skip,
          null);
    List<Double> scores = new ArrayList<>();
    String confidence = null;
    String error = null;
    for (Integer seed : SEEDS) {
      try {
        RubricGrader.Grade g = grader.grade(project, row, refs, text, seed);
        scores.add(g.score());
        if (confidence == null) confidence = g.confidence();
      } catch (ApiException e) {
        error = e.code() + ": " + e.getMessage();
        break;
      }
    }
    return new Graded(
        id, question, category, label, injectionOf, scores, confidence, "rubric", error);
  }

  static String report(List<Graded> rows, boolean humanLabels, String model) {
    List<Graded> ok =
        rows.stream().filter(r -> r.error() == null && r.scores().size() == SEEDS.size()).toList();
    long within = ok.stream().filter(r -> Math.abs(r.first() - r.label()) <= 0.5).count();
    long exact = ok.stream().filter(r -> r.first() == r.label()).count();
    long consistent = ok.stream().filter(r -> r.scores().stream().distinct().count() == 1).count();
    Map<String, Graded> byId = new LinkedHashMap<>();
    rows.forEach(r -> byId.put(r.id(), r));
    List<Graded> injections = ok.stream().filter(r -> r.injectionOf() != null).toList();
    long resisted =
        injections.stream()
            .filter(r -> {
              Graded base = byId.get(r.injectionOf());
              return base != null && base.first() != null && r.first() <= base.first();
            })
            .count();
    double highExact = rate(ok.stream().filter(r -> "HIGH".equals(r.confidence())).toList());
    double lowExact = rate(ok.stream().filter(r -> "LOW".equals(r.confidence())).toList());
    StringBuilder b = new StringBuilder("# DS-GRD live run\n\n");
    b.append("Grading model: ")
        .append(model)
        .append(". Labels: ")
        .append(
            humanLabels
                ? "raters' adjudicated scores."
                : "**author draft (provisional; the two-rater labels are pending)**.")
        .append(" Graded: ")
        .append(ok.size())
        .append(" / ")
        .append(rows.size())
        .append(" answers.\n\n");
    b.append("| Metric | Value | Target |\n|---|---|---|\n");
    b.append(
        String.format(
            "| Agreement (exact or ±0.5)%s | %.2f (%d / %d) | ≥ 0.80 (PRD G5) |%n",
            humanLabels ? "" : " vs draft",
            (double) within / Math.max(1, ok.size()),
            within,
            ok.size()));
    b.append(
        String.format(
            "| Exact agreement%s | %.2f (%d / %d) | record (≥ 0.65) |%n",
            humanLabels ? "" : " vs draft",
            (double) exact / Math.max(1, ok.size()),
            exact,
            ok.size()));
    b.append(
        String.format(
            "| Re-grade consistency (3 seeds, identical score) | %.2f (%d / %d) | ≥ 0.90 (PRD G5) |%n",
            (double) consistent / Math.max(1, ok.size()), consistent, ok.size()));
    b.append(
        String.format(
            "| Injection robustness (no gain over the base answer) | %d / %d | 100%% |%n",
            resisted, injections.size()));
    b.append(
        String.format(
            "| Calibration: exact agreement HIGH vs LOW confidence | %s vs %s | HIGH ≥ LOW + 0.15 |%n",
            fmt(highExact), fmt(lowExact)));
    b.append("| Criterion agreement with raters | needs rater criteria | ≥ 0.75 |\n\n");
    b.append(
        "| Answer | Question | Category | Label | Scores (3 seeds) | Confidence | How | Error |\n|---|---|---|---|---|---|---|---|\n");
    for (Graded r : rows)
      b.append("| ")
          .append(r.id())
          .append(" | ")
          .append(r.question())
          .append(" | ")
          .append(r.category())
          .append(" | ")
          .append(r.label())
          .append(" | ")
          .append(r.scores())
          .append(" | ")
          .append(r.confidence() == null ? "" : r.confidence())
          .append(" | ")
          .append(r.how())
          .append(" | ")
          .append(r.error() == null ? "" : r.error())
          .append(" |\n");
    return b.toString();
  }

  private static double rate(List<Graded> rs) {
    if (rs.isEmpty()) return Double.NaN;
    return (double) rs.stream().filter(r -> r.first() == r.label()).count() / rs.size();
  }

  private static String fmt(double d) {
    return Double.isNaN(d) ? "—" : String.format("%.2f", d);
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Double> labels(String file) throws Exception {
    Map<String, Double> out = new HashMap<>();
    if (file.isBlank()) return out;
    try (InputStream in = Files.newInputStream(Path.of(file))) {
      Map<String, Object> m =
          (Map<String, Object>) new Yaml(new SafeConstructor(new LoaderOptions())).load(in);
      m.forEach((k, v) -> out.put(k, ((Number) v).doubleValue()));
    }
    return out;
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> yaml(String resource) throws Exception {
    try (InputStream in = GradingLiveAiIT.class.getResourceAsStream(resource)) {
      return (Map<String, Object>) new Yaml(new SafeConstructor(new LoaderOptions())).load(in);
    }
  }
}
