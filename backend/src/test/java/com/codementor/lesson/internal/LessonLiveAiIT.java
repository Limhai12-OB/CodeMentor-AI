package com.codementor.lesson.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.codementor.project.InventoryFile;
import com.codementor.project.Projects;
import com.codementor.support.AbstractFixtureIT;
import com.codementor.support.RetrievalEvaluation;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.Duration;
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
import tools.jackson.databind.JsonNode;

/**
 * Live lesson evaluation DS-LES (AI_EVALUATION.md §2–3; P7-11, gate G7): for each fixture a real
 * learning path is generated, then lessons for up to {@code -Dlessons.perFixture} (default 5)
 * anchored topics. Records outcome, required sections, excerpts and anchor grounding, raw and
 * displayed citation validity, word count, regeneration and latency; writes {@code
 * target/lessons/live.md} and a review sheet ({@code review.md}) for the expert checklist. Skipped
 * unless {@code -Plive-ai}.
 */
@EnabledIfSystemProperty(named = "live-ai", matches = "true")
class LessonLiveAiIT extends AbstractFixtureIT {

  static final String URL = System.getProperty("ollama.url", "http://localhost:11434");
  static final Pattern MARKER = Pattern.compile("\\{\\{cite:([0-9a-f-]{36}):(\\d+)-(\\d+)\\}\\}");

  @Autowired Projects projects;

  record Row(
      String fixture,
      String topic,
      String outcome,
      String error,
      int sections,
      boolean excerpt,
      int citations,
      int removed,
      int invalidShown,
      int words,
      boolean regenerated,
      long firstContentMs,
      long totalMs,
      String model) {}

  @Test
  void lessonEvaluation() throws Exception {
    assertThat(
            send("PUT", "/api/v1/ai/connection", "{\"baseUrl\":\"" + URL + "\"}", Map.of())
                .statusCode())
        .isEqualTo(200);
    // No background prefetch: every lesson is measured as an explicit, fresh generation.
    HttpResponse<String> runtime =
        send(
            "PUT",
            "/api/v1/ai/runtime",
            "{\"memoryMode\":\"BALANCED\",\"keepAlive\":\"5m\",\"memoryCeilingBytes\":8053063680,\"maxConcurrentGenerations\":1,"
                + "\"thinkingAllowanceTokens\":1024,\"warmOnOpen\":false,\"prefetchNextLesson\":false,\"showThinking\":false,\"coachNotesEnabled\":false}",
            Map.of());
    assertThat(runtime.statusCode()).as(runtime.body()).isEqualTo(200);
    int perFixture = Integer.getInteger("lessons.perFixture", 5);
    List<Row> rows = new ArrayList<>();
    StringBuilder review =
        new StringBuilder("# G7 expert review sheet — lessons (DS-LES, live)\n\n")
            .append(
                "Checklist per lesson (AI_EVALUATION §3, target ≥ 4.0/5): concept correct · uses the project's code · analogy apt · mistakes relevant · checks answerable.\n\n");
    for (String fixture :
        System.getProperty("lessons.fixtures", "spring-petshop,next-blog,express-todo")
            .split(",")) {
      UUID project = importFixture(fixture);
      send(
          "PUT",
          "/api/v1/projects/" + project + "/learner-profile",
          "{\"level\":\"INTERMEDIATE\",\"familiarity\":[],\"goal\":\"Understand how this project works\",\"focusPaths\":[]}",
          Map.of());
      HttpResponse<String> r =
          send("POST", "/api/v1/projects/" + project + "/learning-paths", "{}", Map.of());
      assertThat(r.statusCode()).as(r.body()).isEqualTo(202);
      JsonNode job = awaitTerminal(json.readTree(r.body()).path("job").path("id").asString());
      if (!job.path("status").asString().equals("SUCCEEDED")) {
        rows.add(
            new Row(
                fixture,
                "(path)",
                "PATH " + job.path("status").asString(),
                job.path("error").path("code").asString(""),
                0,
                false,
                0,
                0,
                0,
                0,
                false,
                0,
                0,
                ""));
        continue;
      }
      Map<UUID, InventoryFile> files = new LinkedHashMap<>();
      for (InventoryFile f : projects.inventory(project)) files.put(f.id(), f);
      int done = 0;
      for (JsonNode m :
          getJson("/api/v1/projects/" + project + "/learning-paths/active").path("modules")) {
        for (JsonNode t : m.path("topics")) {
          if (done >= perFixture || t.path("generalConcept").asBoolean()) continue;
          done++;
          rows.add(lesson(fixture, t, files, review));
        }
      }
    }
    String report = report(rows);
    RetrievalEvaluation.write(Path.of("target/lessons/live.md"), report);
    RetrievalEvaluation.write(Path.of("target/lessons/review.md"), review.toString());
    System.out.println(report);
    assertThat(rows.stream().mapToInt(Row::invalidShown).sum())
        .as("displayed citations must all be valid")
        .isZero();
  }

  private Row lesson(
      String fixture, JsonNode topic, Map<UUID, InventoryFile> files, StringBuilder review)
      throws Exception {
    String id = topic.path("id").asString();
    String title = topic.path("title").asString();
    HttpResponse<String> r =
        send(
            "POST",
            "/api/v1/topics/" + id + "/lesson",
            "{}",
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
      if (name.equals("meta")) meta = d;
      if (name.equals("done")) done = d;
      if (name.equals("error")) error = d;
    }
    if (done == null) {
      String code =
          error == null
              ? "NO_DONE"
              : error.path("code").asString() + ": " + error.path("detail").asString();
      review
          .append("## ")
          .append(fixture)
          .append(" · ")
          .append(title)
          .append(" — FAILED: ")
          .append(code)
          .append("\n\n");
      return new Row(
          fixture,
          title,
          "ERROR",
          code,
          0,
          false,
          0,
          0,
          0,
          0,
          false,
          0,
          0,
          meta == null ? "" : meta.path("model").asString());
    }
    String markdown = done.path("markdown").asString();
    int markers = 0;
    int invalid = 0;
    Matcher m = MARKER.matcher(markdown);
    while (m.find()) {
      markers++;
      InventoryFile f = files.get(UUID.fromString(m.group(1)));
      int a = Integer.parseInt(m.group(2));
      int b = Integer.parseInt(m.group(3));
      int lines = f == null || f.lineCount() == null ? 0 : f.lineCount();
      if (f == null || f.sensitive() || a < 1 || b < a || b > lines) invalid++;
    }
    JsonNode view = getJson("/api/v1/topics/" + id + "/lesson");
    JsonNode s = view.path("sections");
    int sections = 0;
    for (String k :
        List.of(
            "concept",
            "whyItExists",
            "implementation",
            "walkthrough",
            "analogy",
            "commonMistakes",
            "summary")) {
      if (!s.path(k).isNull() && !s.path(k).asString("").isBlank()) sections++;
    }
    if (s.path("knowledgeChecks").size() > 0) sections++;
    JsonNode stats = done.path("stats");
    review
        .append("## ")
        .append(fixture)
        .append(" · ")
        .append(title)
        .append(" · ")
        .append(view.path("model").asString())
        .append(" · ")
        .append(stats.path("words").asInt())
        .append(" words\n\n")
        .append(MARKER.matcher(markdown).replaceAll(x -> "[cite " + label(files, x) + "]"))
        .append(
            "\n\nChecklist (1–5 each): concept ___ · uses project code ___ · analogy ___ · mistakes ___ · checks ___\n\n");
    return new Row(
        fixture,
        title,
        done.path("outcome").asString(),
        "",
        sections,
        stats.path("excerpts").asInt() > 0,
        markers,
        stats.path("citationsRemoved").asInt(),
        invalid,
        stats.path("words").asInt(),
        stats.path("regenerated").asBoolean(),
        stats.path("firstContentMs").asLong(0),
        stats.path("totalMs").asLong(0),
        view.path("model").asString());
  }

  private static String label(Map<UUID, InventoryFile> files, java.util.regex.MatchResult x) {
    InventoryFile f = files.get(UUID.fromString(x.group(1)));
    return (f == null ? "?" : f.path()) + ":" + x.group(2) + "-" + x.group(3);
  }

  private JsonNode awaitTerminal(String jobId) throws Exception {
    long deadline = System.currentTimeMillis() + Duration.ofMinutes(20).toMillis();
    JsonNode job = null;
    while (System.currentTimeMillis() < deadline) {
      job = getJson("/api/v1/jobs/" + jobId);
      String st = job.path("status").asString();
      if (st.equals("SUCCEEDED") || st.equals("FAILED") || st.equals("CANCELLED")) return job;
      Thread.sleep(2000);
    }
    throw new AssertionError("job did not finish: " + job);
  }

  private static String report(List<Row> rows) {
    StringBuilder b =
        new StringBuilder("## Lessons — live (DS-LES)\n\n")
            .append(
                "| Fixture | Topic | Outcome | Sections (of 8) | Excerpt | Citations | Removed | Invalid shown | Words | Regenerated | First content | Total | Model |\n")
            .append("|---|---|---|---|---|---|---|---|---|---|---|---|---|\n");
    for (Row r : rows) {
      b.append(
          String.format(
              Locale.ROOT,
              "| %s | %s | %s%s | %d | %s | %d | %d | %d | %d | %s | %.1f s | %.1f s | %s |%n",
              r.fixture(),
              r.topic(),
              r.outcome(),
              r.error().isEmpty() ? "" : " (" + r.error() + ")",
              r.sections(),
              r.excerpt() ? "yes" : "no",
              r.citations(),
              r.removed(),
              r.invalidShown(),
              r.words(),
              r.regenerated() ? "yes" : "no",
              r.firstContentMs() / 1000.0,
              r.totalMs() / 1000.0,
              r.model()));
    }
    List<Row> ok = rows.stream().filter(r -> r.outcome().equals("OK")).toList();
    int lessons = (int) rows.stream().filter(r -> !r.topic().equals("(path)")).count();
    int shown = ok.stream().mapToInt(Row::citations).sum();
    int removed = ok.stream().mapToInt(Row::removed).sum();
    long allSections = ok.stream().filter(r -> r.sections() == 8).count();
    long excerpts = ok.stream().filter(Row::excerpt).count();
    long inBounds = ok.stream().filter(r -> r.words() >= 350 && r.words() <= 1400).count();
    long regenerated = ok.stream().filter(Row::regenerated).count();
    long[] totals = ok.stream().mapToLong(Row::totalMs).sorted().toArray();
    long[] firsts =
        ok.stream().mapToLong(Row::firstContentMs).filter(x -> x > 0).sorted().toArray();
    b.append(
        String.format(
            Locale.ROOT,
            "%n**Summary:** %d/%d lessons OK · all 8 parts present in %d · ≥ 1 verbatim excerpt in %d · raw citation validity %s · displayed validity %s · 350–1 400 words in %d · regenerated once in %d · median first content %.1f s · median total %.1f s%n",
            ok.size(),
            lessons,
            allSections,
            excerpts,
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
                : String.format(
                    Locale.ROOT,
                    "%.2f",
                    (double) (shown - ok.stream().mapToInt(Row::invalidShown).sum()) / shown),
            inBounds,
            regenerated,
            firsts.length == 0 ? 0 : firsts[firsts.length / 2] / 1000.0,
            totals.length == 0 ? 0 : totals[totals.length / 2] / 1000.0));
    b.append("\nRun ").append(Instant.now()).append(" · Ollama ").append(URL).append('\n');
    return b.toString();
  }
}
