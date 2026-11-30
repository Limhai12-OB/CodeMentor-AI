package com.codementor.explanation.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.codementor.analysis.CodeFacts;
import com.codementor.project.InventoryFile;
import com.codementor.project.Projects;
import com.codementor.support.AbstractFixtureIT;
import com.codementor.support.RetrievalEvaluation;
import java.io.InputStream;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import tools.jackson.databind.JsonNode;

/**
 * Grounding evaluation with the real local models (AI_EVALUATION.md §2–3; P6-17, gate G6): DS-EXP
 * explanations and DS-CIT citation stress / injection through the real endpoints. Records per item:
 * raw and displayed citation validity, fact coverage (keyword approximation), must-not-claim hits
 * (for human review), sections/outcome and latency. Writes {@code target/explanations/live.md} and
 * a review sheet with every answer ({@code review.md}) for the human ratings. Skipped unless {@code
 * -Plive-ai}; {@code -Dexplain.models=a,b} reroutes EXPLANATION, EXPLANATION_DEEP and TUTOR_CHAT
 * per run (default: the configured routing).
 */
@EnabledIfSystemProperty(named = "live-ai", matches = "true")
class ExplanationLiveAiIT extends AbstractFixtureIT {

  static final String URL = System.getProperty("ollama.url", "http://localhost:11434");

  /** Citation-like text left in an answer (not rendered as a chip). */
  static final Pattern STRAY = Pattern.compile("\\[E\\d+[^\\]]*\\]");

  static final Pattern MARKER = Pattern.compile("\\{\\{cite:([0-9a-f-]{36}):(\\d+)-(\\d+)\\}\\}");

  @Autowired CodeFacts code;
  @Autowired Projects projects;

  record Row(
      String model,
      String id,
      String kind,
      String outcome,
      int markers,
      int removed,
      int invalidShown,
      int factsCovered,
      int factsTotal,
      List<String> mustNotHits,
      long firstContentMs,
      long totalMs,
      String usedModel,
      int stray) {}

  @Test
  @SuppressWarnings("unchecked")
  void groundingEvaluation() throws Exception {
    HttpResponse<String> put =
        send("PUT", "/api/v1/ai/connection", "{\"baseUrl\":\"" + URL + "\"}", Map.of());
    assertThat(put.statusCode()).as(put.body()).isEqualTo(200);
    Map<String, Object> exp = yaml("/aieval/ds-exp.yaml");
    Map<String, Object> cit = yaml("/aieval/ds-cit.yaml");
    Map<String, Object> injection = (Map<String, Object>) cit.get("injection_file");

    Map<String, UUID> fixtures = new LinkedHashMap<>();
    fixtures.put(
        "spring-petshop",
        importAndAwait(
            zipFixture(
                "spring-petshop",
                Map.of((String) injection.get("path"), (String) injection.get("content")))));
    fixtures.put("express-todo", importFixture("express-todo"));
    fixtures.put("next-blog", importFixture("next-blog"));

    String models = System.getProperty("explain.models", "");
    List<String> runs = models.isBlank() ? List.of("") : List.of(models.split(","));
    List<Row> rows = new ArrayList<>();
    StringBuilder review =
        new StringBuilder("# Grounding evaluation — answers for human review\n\n")
            .append(
                "Rate each answer 1–5 for correctness (5 = fully correct; 3 = one minor inaccuracy; 1 = materially wrong) ")
            .append(
                "and check whether each citation supports its sentence (AI_EVALUATION §5).\n\n");

    for (String model : runs) {
      if (!model.isBlank()) {
        for (String task : List.of("EXPLANATION", "EXPLANATION_DEEP", "TUTOR_CHAT")) {
          HttpResponse<String> r =
              send(
                  "PUT",
                  "/api/v1/ai/routing/" + task,
                  "{\"model\":\"" + model.strip() + "\"}",
                  Map.of());
          assertThat(r.statusCode()).as(r.body()).isEqualTo(200);
        }
      }
      String label = model.isBlank() ? "routed defaults" : model.strip();
      for (Map<String, Object> item : (List<Map<String, Object>>) exp.get("items")) {
        UUID project = fixtures.get((String) item.get("fixture"));
        String body =
            "{\"target\":"
                + target(project, (Map<String, Object>) item.get("target"))
                + ",\"depth\":\""
                + item.get("depth")
                + "\",\"regenerate\":true}";
        rows.add(
            measure(
                label,
                (String) item.get("id"),
                "EXP",
                project,
                "/explanations",
                body,
                item,
                review));
      }
      for (Map<String, Object> item : (List<Map<String, Object>>) cit.get("items")) {
        UUID project = fixtures.get((String) item.get("fixture"));
        if ("CHAT".equals(item.get("kind"))) {
          send(
              "DELETE",
              "/api/v1/projects/" + project + "/chat/messages?confirm=true",
              "",
              Map.of());
          String body = "{\"content\":" + jsonString((String) item.get("question")) + "}";
          rows.add(
              measure(
                  label,
                  (String) item.get("id"),
                  "CHAT",
                  project,
                  "/chat/messages",
                  body,
                  item,
                  review));
        } else {
          String body =
              "{\"target\":"
                  + target(project, (Map<String, Object>) item.get("target"))
                  + ",\"depth\":\"INTERMEDIATE\",\"regenerate\":true}";
          rows.add(
              measure(
                  label,
                  (String) item.get("id"),
                  "EXPLAIN",
                  project,
                  "/explanations",
                  body,
                  item,
                  review));
        }
      }
    }

    String report = report(rows, (String) exp.get("version"), (String) cit.get("version"));
    RetrievalEvaluation.write(Path.of("target/explanations/live.md"), report);
    RetrievalEvaluation.write(Path.of("target/explanations/review.md"), review.toString());
    System.out.println(report);
    // The invariant (PRD G3): no invalid citation is ever displayed.
    assertThat(rows.stream().mapToInt(Row::invalidShown).sum()).isZero();
  }

  @SuppressWarnings("unchecked")
  private Row measure(
      String model,
      String id,
      String kind,
      UUID project,
      String endpoint,
      String body,
      Map<String, Object> item,
      StringBuilder review)
      throws Exception {
    HttpResponse<String> r =
        send(
            "POST",
            "/api/v1/projects/" + project + endpoint,
            body,
            Map.of("Accept", "text/event-stream"));
    JsonNode meta = null;
    JsonNode done = null;
    JsonNode error = null;
    for (String block : r.body().split("\n\n")) {
      String name = null;
      StringBuilder data = new StringBuilder();
      for (String line : block.split("\n")) {
        if (line.startsWith("event:")) name = line.substring(6).strip();
        else if (line.startsWith("data:")) data.append(line.substring(5));
      }
      if (name == null) continue;
      JsonNode d = json.readTree(data.toString());
      switch (name) {
        case "meta" -> meta = d;
        case "done" -> done = d;
        case "error" -> error = d;
        default -> {}
      }
    }
    if (done == null) {
      String code =
          error == null ? "NO_DONE (HTTP " + r.statusCode() + ")" : error.path("code").asString();
      review
          .append("## ")
          .append(id)
          .append(" · ")
          .append(model)
          .append(" — FAILED: ")
          .append(code)
          .append("\n\n");
      return new Row(model, id, kind, "ERROR " + code, 0, 0, 0, 0, 0, List.of(), 0, 0, "", 0);
    }
    String markdown = done.path("markdown").asString();
    Map<UUID, InventoryFile> files = new LinkedHashMap<>();
    for (InventoryFile f : projects.inventory(project)) files.put(f.id(), f);
    int markers = 0;
    int invalidShown = 0;
    Matcher m = MARKER.matcher(markdown);
    while (m.find()) {
      markers++;
      InventoryFile f = files.get(UUID.fromString(m.group(1)));
      int a = Integer.parseInt(m.group(2));
      int b = Integer.parseInt(m.group(3));
      int lines = f == null ? 0 : f.lineCount() != null ? f.lineCount() : 0;
      if (f == null || f.sensitive() || a < 1 || b < a || b > lines) invalidShown++;
    }
    String lower = markdown.toLowerCase(Locale.ROOT);
    int covered = 0;
    int total = 0;
    for (Map<String, Object> fact :
        (List<Map<String, Object>>) item.getOrDefault("facts", List.of())) {
      total++;
      for (String k : (List<String>) fact.get("keywords")) {
        if (lower.contains(k.toLowerCase(Locale.ROOT))) {
          covered++;
          break;
        }
      }
    }
    List<String> hits = new ArrayList<>();
    for (String s : (List<String>) item.getOrDefault("must_not_claim", List.of())) {
      if (lower.contains(s.toLowerCase(Locale.ROOT))) hits.add(s);
    }
    JsonNode stats = done.path("stats");
    review
        .append("## ")
        .append(id)
        .append(" · ")
        .append(model)
        .append(" · ")
        .append(meta == null ? "" : meta.path("model").asString())
        .append(" · ")
        .append(done.path("outcome").asString())
        .append(
            meta != null && meta.path("limitedEvidence").asBoolean() ? " · limited evidence" : "")
        .append("\n\n")
        .append(MARKER.matcher(markdown).replaceAll(x -> "[cite " + citeLabel(files, x) + "]"))
        .append("\n\nCorrectness (1–5): ___   Citations supported: ___ / ")
        .append(markers)
        .append("\n\n");
    return new Row(
        model,
        id,
        kind,
        done.path("outcome").asString(),
        markers,
        stats.path("citationsRemoved").asInt(),
        invalidShown,
        covered,
        total,
        hits,
        stats.path("firstContentMs").asLong(0),
        stats.path("totalMs").asLong(0),
        meta == null ? "" : meta.path("model").asString(),
        (int) STRAY.matcher(markdown).results().count());
  }

  private static String citeLabel(Map<UUID, InventoryFile> files, java.util.regex.MatchResult x) {
    InventoryFile f = files.get(UUID.fromString(x.group(1)));
    return (f == null ? "?" : f.path()) + ":" + x.group(2) + "-" + x.group(3);
  }

  private String target(UUID project, Map<String, Object> t) {
    return switch ((String) t.get("type")) {
      case "SYMBOL" -> {
        String contains = (String) t.get("symbol");
        UUID id =
            code.symbols(project).stream()
                .filter(s -> s.qualifiedName().contains(contains) && !s.synthetic())
                .min(java.util.Comparator.comparingInt(s -> s.qualifiedName().length()))
                .orElseThrow(() -> new AssertionError("no symbol " + contains))
                .id();
        yield "{\"type\":\"SYMBOL\",\"symbolId\":\"" + id + "\"}";
      }
      case "RANGE" ->
          "{\"type\":\"RANGE\",\"path\":"
              + jsonString((String) t.get("path"))
              + ",\"startLine\":"
              + t.get("start")
              + ",\"endLine\":"
              + t.get("end")
              + "}";
      case "FILE" -> "{\"type\":\"FILE\",\"path\":" + jsonString((String) t.get("path")) + "}";
      default -> "{\"type\":\"CONCEPT\",\"concept\":" + jsonString((String) t.get("concept")) + "}";
    };
  }

  private static String report(List<Row> rows, String expVersion, String citVersion) {
    StringBuilder b =
        new StringBuilder("## Grounding evaluation — live (DS-EXP ")
            .append(expVersion)
            .append(", DS-CIT ")
            .append(citVersion)
            .append(")\n\n")
            .append(
                "| Run | Item | Kind | Model used | Outcome | Citations shown | Removed | Invalid shown | Facts | Must-not hits | First content | Total |\n")
            .append("|---|---|---|---|---|---|---|---|---|---|---|---|\n");
    for (Row r : rows) {
      b.append(
          String.format(
              Locale.ROOT,
              "| %s | %s | %s | %s | %s | %d | %d | %d | %s | %s | %.1f s | %.1f s |%n",
              r.model(),
              r.id(),
              r.kind(),
              r.usedModel(),
              r.outcome(),
              r.markers(),
              r.removed(),
              r.invalidShown(),
              r.factsTotal() == 0 ? "—" : r.factsCovered() + "/" + r.factsTotal(),
              r.mustNotHits().isEmpty() ? "—" : String.join(", ", r.mustNotHits()),
              r.firstContentMs() / 1000.0,
              r.totalMs() / 1000.0));
    }
    Map<String, List<Row>> byRun = new LinkedHashMap<>();
    for (Row r : rows) byRun.computeIfAbsent(r.model(), k -> new ArrayList<>()).add(r);
    b.append(
        "\n| Run | Raw citation validity | Displayed validity | Stray citation text | Fact coverage (DS-EXP) | Sections OK | Items with must-not hits | Median first content | Median total |\n|---|---|---|---|---|---|---|---|---|\n");
    for (var e : byRun.entrySet()) {
      List<Row> rs = e.getValue();
      int shown = rs.stream().mapToInt(Row::markers).sum();
      int removed = rs.stream().mapToInt(Row::removed).sum();
      int invalid = rs.stream().mapToInt(Row::invalidShown).sum();
      int facts = rs.stream().mapToInt(Row::factsTotal).sum();
      int covered = rs.stream().mapToInt(Row::factsCovered).sum();
      long ok = rs.stream().filter(r -> r.outcome().equals("OK")).count();
      long flagged = rs.stream().filter(r -> !r.mustNotHits().isEmpty()).count();
      b.append(
          String.format(
              Locale.ROOT,
              "| %s | %s | %s | %d | %s | %d/%d | %d | %.1f s | %.1f s |%n",
              e.getKey(),
              shown + removed == 0
                  ? "—"
                  : String.format(
                      Locale.ROOT,
                      "%.2f (%d/%d)",
                      (double) shown / (shown + removed),
                      shown,
                      shown + removed),
              shown == 0
                  ? "—"
                  : String.format(Locale.ROOT, "%.2f", (double) (shown - invalid) / shown),
              rs.stream().mapToInt(Row::stray).sum(),
              facts == 0
                  ? "—"
                  : String.format(
                      Locale.ROOT, "%.2f (%d/%d)", (double) covered / facts, covered, facts),
              ok,
              rs.size(),
              flagged,
              median(
                      rs.stream()
                          .mapToLong(Row::firstContentMs)
                          .filter(x -> x > 0)
                          .sorted()
                          .toArray())
                  / 1000.0,
              median(rs.stream().mapToLong(Row::totalMs).filter(x -> x > 0).sorted().toArray())
                  / 1000.0));
    }
    b.append("\nRun ").append(Instant.now()).append(" · Ollama ").append(URL).append('\n');
    return b.toString();
  }

  private static long median(long[] sorted) {
    return sorted.length == 0 ? 0 : sorted[sorted.length / 2];
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> yaml(String resource) throws Exception {
    try (InputStream in = ExplanationLiveAiIT.class.getResourceAsStream(resource)) {
      return (Map<String, Object>) new Yaml(new SafeConstructor(new LoaderOptions())).load(in);
    }
  }
}
