package com.codementor.assessment.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.codementor.support.AbstractFixtureIT;
import com.codementor.support.RetrievalEvaluation;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.JsonNode;

/**
 * DS-QZ live evaluation (AI_EVALUATION §3, P8-17) against the local Ollama: a learning path per
 * fixture, then a quiz for up to {@code -Dquiz.perFixture} (default 5) topics each (15 topics), for
 * each generator in {@code -Dquiz.generators} (comma list; empty = routed defaults). Records
 * success, validity after semantic validation (target ≥ 0.85, PRD G5), verifier agreement and
 * latency, writes {@code target/quizzes/live.md} and a human review sheet ({@code review.md}), and
 * runs one quiz journey end to end (answer, submit, real rubric grading). Skipped unless {@code
 * -Plive-ai}.
 */
@EnabledIfSystemProperty(named = "live-ai", matches = "true")
class QuizLiveAiIT extends AbstractFixtureIT {

  static final String URL = System.getProperty("ollama.url", "http://localhost:11434");

  @Autowired JdbcClient jdbc;

  record Row(
      String generator,
      String fixture,
      String topic,
      String status,
      String error,
      int generated,
      int valid,
      int verified,
      boolean regenerated,
      int questions,
      String types,
      long ms) {}

  @Test
  void dsQz() throws Exception {
    assertThat(
            send("PUT", "/api/v1/ai/connection", "{\"baseUrl\":\"" + URL + "\"}", Map.of())
                .statusCode())
        .isEqualTo(200);
    send(
        "PUT",
        "/api/v1/ai/runtime",
        "{\"memoryMode\":\"BALANCED\",\"keepAlive\":\"5m\",\"memoryCeilingBytes\":8053063680,\"maxConcurrentGenerations\":1,"
            + "\"thinkingAllowanceTokens\":1024,\"warmOnOpen\":false,\"prefetchNextLesson\":false,\"showThinking\":false,\"coachNotesEnabled\":false}",
        Map.of());
    String verifier = System.getProperty("quiz.verifier", "");
    if (!verifier.isBlank()) route("QUIZ_VERIFICATION", verifier);
    int perFixture = Integer.getInteger("quiz.perFixture", 5);

    // Topics: one path per fixture, generated once and shared by every generator.
    Map<String, List<JsonNode>> topics = new LinkedHashMap<>();
    for (String fixture :
        System.getProperty("quiz.fixtures", "spring-petshop,next-blog,express-todo").split(",")) {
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
      List<JsonNode> list = new ArrayList<>();
      if (job.path("status").asString().equals("SUCCEEDED")) {
        for (JsonNode m :
            getJson("/api/v1/projects/" + project + "/learning-paths/active").path("modules"))
          for (JsonNode t : m.path("topics"))
            if (list.size() < perFixture && !t.path("generalConcept").asBoolean()) list.add(t);
      }
      topics.put(fixture, list);
    }

    List<Row> rows = new ArrayList<>();
    StringBuilder review =
        new StringBuilder("# G8 review sheet: quizzes (DS-QZ, live)\n\n")
            .append(
                "For each question (AI_EVALUATION §3, target ≥ 0.90 acceptable): key correct · unambiguous · answerable from the evidence · non-trivial. Mark ✓/✗ per column.\n\n");
    String journeyQuiz = null;
    for (String generator : System.getProperty("quiz.generators", "").split(",", -1)) {
      if (!generator.isBlank()) route("QUIZ_GENERATION", generator.strip());
      String label = generator.isBlank() ? "routed defaults" : generator.strip();
      review.append("## Generator: ").append(label).append("\n\n");
      for (var e : topics.entrySet()) {
        for (JsonNode t : e.getValue()) {
          Row row = quiz(label, e.getKey(), t, review);
          rows.add(row);
          if (journeyQuiz == null && row.status().equals("SUCCEEDED"))
            journeyQuiz = lastQuiz(t.path("id").asString());
        }
      }
    }
    String journey =
        journeyQuiz == null ? "No quiz succeeded; journey not run." : journey(journeyQuiz);
    String report =
        report(rows)
            + "\n## Journey (journey 8 at the API level, real grading)\n\n"
            + journey
            + "\n";
    RetrievalEvaluation.write(Path.of("target/quizzes/live.md"), report);
    RetrievalEvaluation.write(Path.of("target/quizzes/review.md"), review.toString());
    System.out.println(report);
  }

  private void route(String task, String model) throws Exception {
    HttpResponse<String> r =
        send("PUT", "/api/v1/ai/routing/" + task, "{\"model\":\"" + model + "\"}", Map.of());
    assertThat(r.statusCode()).as(r.body()).isEqualTo(200);
  }

  private String lastQuiz(String topicId) throws Exception {
    for (JsonNode q : getJson("/api/v1/topics/" + topicId + "/quizzes"))
      if (q.path("status").asString().equals("READY")) return q.path("id").asString();
    return null;
  }

  private Row quiz(String generator, String fixture, JsonNode topic, StringBuilder review)
      throws Exception {
    String id = topic.path("id").asString();
    String title = topic.path("title").asString();
    long t0 = System.nanoTime();
    HttpResponse<String> r =
        send("POST", "/api/v1/topics/" + id + "/quizzes", "{\"questionCount\": 5}", Map.of());
    if (r.statusCode() != 202)
      return new Row(
          generator, fixture, title, "HTTP " + r.statusCode(), r.body(), 0, 0, 0, false, 0, "", 0);
    JsonNode started = json.readTree(r.body());
    JsonNode job = awaitTerminal(started.path("job").path("id").asString());
    long ms = Duration.ofNanos(System.nanoTime() - t0).toMillis();
    JsonNode c = job.path("counters");
    String status = job.path("status").asString();
    String error =
        job.path("error").isMissingNode() || job.path("error").isNull()
            ? ""
            : job.path("error").path("code").asString("");
    int questions = 0;
    String types = "";
    if (status.equals("SUCCEEDED")) {
      String quizId = started.path("quizId").asString();
      JsonNode view = getJson("/api/v1/quizzes/" + quizId);
      questions = view.path("questions").size();
      List<String> ts = new ArrayList<>();
      view.path("questions").forEach(q -> ts.add(q.path("type").asString()));
      types = String.join(" ", ts);
      reviewQuiz(fixture, title, UUID.fromString(quizId), view, review);
    } else {
      review
          .append("### ")
          .append(fixture)
          .append(" · ")
          .append(title)
          .append(" — ")
          .append(status)
          .append(" ")
          .append(error)
          .append("\n\n");
    }
    return new Row(
        generator,
        fixture,
        title,
        status,
        error,
        c.path("generated").asInt(),
        c.path("valid").asInt(),
        c.path("verified").asInt(),
        c.path("regenerated").asInt() > 0,
        questions,
        types,
        ms);
  }

  private void reviewQuiz(
      String fixture, String title, UUID quizId, JsonNode view, StringBuilder review) {
    review.append("### ").append(fixture).append(" · ").append(title).append("\n\n");
    review.append(
        "| # | Type | Question | Key / model answer | Key ✓ | Unambiguous ✓ | Answerable ✓ | Non-trivial ✓ |\n|---|---|---|---|---|---|---|---|\n");
    int n = 0;
    for (JsonNode q : view.path("questions")) {
      n++;
      String qid = q.path("id").asString();
      Map<String, Object> row =
          jdbc.sql(
                  "SELECT expected_answer::text AS exp, explanation, hint FROM quiz_question WHERE id = :q")
              .param("q", UUID.fromString(qid))
              .query((rs, i) -> {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("exp", rs.getString("exp"));
                m.put("explanation", rs.getString("explanation"));
                m.put("hint", rs.getString("hint"));
                return m;
              })
              .single();
      JsonNode exp = json.readTree((String) row.get("exp"));
      String key;
      if (exp.has("correctIndex"))
        key =
            "("
                + (char) ('A' + exp.get("correctIndex").asInt())
                + ") "
                + q.path("options").get(exp.get("correctIndex").asInt()).asString();
      else if (exp.has("boolean")) key = exp.get("boolean").asBoolean() ? "True" : "False";
      else if (exp.has("accepted"))
        key =
            "accepted: "
                + exp.get("accepted")
                + " · model: "
                + exp.path("modelAnswer").asString("");
      else key = "model: " + exp.path("modelAnswer").asString("");
      StringBuilder prompt = new StringBuilder(q.path("prompt").asString());
      if (q.path("options").isArray()) {
        int i = 0;
        for (JsonNode o : q.path("options"))
          prompt.append(" (").append((char) ('A' + i++)).append(") ").append(o.asString());
      }
      if (q.path("excerpt").isObject()) {
        JsonNode x = q.path("excerpt");
        prompt
            .append(" [code: ")
            .append(x.path("path").asString())
            .append(" ")
            .append(x.path("startLine").asInt())
            .append("–")
            .append(x.path("endLine").asInt());
        if (x.path("modified").isObject())
          prompt
              .append(", modified line ")
              .append(x.path("modified").path("line").asInt())
              .append(": ")
              .append(x.path("modified").path("operator").asString());
        prompt.append("]");
      }
      review
          .append("| ")
          .append(n)
          .append(" | ")
          .append(q.path("type").asString())
          .append(" | ")
          .append(cell(prompt.toString()))
          .append(" | ")
          .append(cell(key))
          .append(" |  |  |  |  |\n");
    }
    review.append("\n");
  }

  private static String cell(String s) {
    return s.replace("|", "\\|").replace("\n", " ");
  }

  /**
   * Journey 8 at the API level: answer every question (keys for objective, model answers for text),
   * submit, grade.
   */
  private String journey(String quizId) throws Exception {
    HttpResponse<String> s = send("POST", "/api/v1/quizzes/" + quizId + "/attempts", "", Map.of());
    String attempt = json.readTree(s.body()).path("id").asString();
    JsonNode view = getJson("/api/v1/quizzes/" + quizId);
    for (JsonNode q : view.path("questions")) {
      String qid = q.path("id").asString();
      JsonNode exp =
          json.readTree(
              jdbc.sql("SELECT expected_answer::text FROM quiz_question WHERE id = :q")
                  .param("q", UUID.fromString(qid))
                  .query(String.class)
                  .single());
      String body =
          exp.has("correctIndex")
              ? "{\"selectedIndex\": " + exp.get("correctIndex").asInt() + "}"
              : exp.has("boolean")
                  ? "{\"booleanAnswer\": " + exp.get("boolean").asBoolean() + "}"
                  : "{\"text\": "
                      + jsonString(exp.path("modelAnswer").asString("I am not sure."))
                      + "}";
      send("PUT", "/api/v1/attempts/" + attempt + "/answers/" + qid, body, Map.of());
    }
    long t0 = System.nanoTime();
    HttpResponse<String> submit =
        send("POST", "/api/v1/attempts/" + attempt + "/submit", "", Map.of());
    JsonNode r = json.readTree(submit.body());
    if (!r.path("gradingJob").isNull()) awaitTerminal(r.path("gradingJob").path("id").asString());
    long ms = Duration.ofNanos(System.nanoTime() - t0).toMillis();
    JsonNode result = getJson("/api/v1/attempts/" + attempt);
    StringBuilder out = new StringBuilder();
    out.append("Submit returned ")
        .append(submit.statusCode())
        .append("; final status ")
        .append(result.path("status").asString())
        .append(", score ")
        .append(result.path("score").asString())
        .append(", objective ")
        .append(result.path("objective").path("correct").asInt())
        .append("/")
        .append(result.path("objective").path("total").asInt())
        .append(", AI-evaluated ")
        .append(result.path("aiEvaluated").asInt())
        .append(", grading took ")
        .append(ms)
        .append(" ms.\n\n");
    out.append("| Type | Status | Score | Confidence | Grader |\n|---|---|---|---|---|\n");
    int i = 0;
    for (JsonNode a : result.path("results")) {
      out.append("| ")
          .append(view.path("questions").get(i++).path("type").asString())
          .append(" | ")
          .append(a.path("status").asString())
          .append(" | ")
          .append(a.path("score").asString())
          .append(" | ")
          .append(a.path("confidence").asString(""))
          .append(" | ")
          .append(a.path("grader").asString(""))
          .append(" |\n");
    }
    // A dispute round-trip on the first answer (journey 8).
    String first = result.path("results").get(0).path("questionId").asString();
    HttpResponse<String> d =
        send(
            "POST",
            "/api/v1/attempts/" + attempt + "/answers/" + first + "/dispute",
            "{\"reason\": \"journey check\"}",
            Map.of());
    out.append("\nDispute: HTTP ")
        .append(d.statusCode())
        .append(", disputed=")
        .append(json.readTree(d.body()).path("disputed").asBoolean())
        .append("\n");
    return out.toString();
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

  static String report(List<Row> rows) {
    StringBuilder b = new StringBuilder("# DS-QZ live run\n\n");
    Map<String, List<Row>> by = new LinkedHashMap<>();
    for (Row r : rows) by.computeIfAbsent(r.generator(), k -> new ArrayList<>()).add(r);
    b.append(
        "| Generator | Quizzes OK | Valid / generated (≥ 0.85) | Verifier agreement (verified / valid) | Regenerated | Median s | Questions |\n|---|---|---|---|---|---|---|\n");
    for (var e : by.entrySet()) {
      List<Row> rs = e.getValue();
      long ok = rs.stream().filter(r -> r.status().equals("SUCCEEDED")).count();
      int gen = rs.stream().mapToInt(Row::generated).sum();
      int valid = rs.stream().mapToInt(Row::valid).sum();
      int verified = rs.stream().mapToInt(Row::verified).sum();
      long regen = rs.stream().filter(Row::regenerated).count();
      List<Long> ms = rs.stream().map(Row::ms).sorted().toList();
      int qs = rs.stream().mapToInt(Row::questions).sum();
      b.append("| ")
          .append(e.getKey())
          .append(" | ")
          .append(ok)
          .append(" / ")
          .append(rs.size())
          .append(" | ")
          .append(
              gen == 0 ? "—" : String.format("%.2f (%d / %d)", (double) valid / gen, valid, gen))
          .append(" | ")
          .append(
              valid == 0
                  ? "—"
                  : String.format("%.2f (%d / %d)", (double) verified / valid, verified, valid))
          .append(" | ")
          .append(regen)
          .append(" | ")
          .append(ms.isEmpty() ? "—" : String.format("%.1f", ms.get(ms.size() / 2) / 1000.0))
          .append(" | ")
          .append(qs)
          .append(" |\n");
    }
    b.append(
        "\n| Generator | Fixture | Topic | Status | Generated | Valid | Verified | Regen | Questions | Types | s |\n|---|---|---|---|---|---|---|---|---|---|---|\n");
    for (Row r : rows) {
      b.append("| ")
          .append(r.generator())
          .append(" | ")
          .append(r.fixture())
          .append(" | ")
          .append(cell(r.topic()))
          .append(" | ")
          .append(r.status())
          .append(r.error().isEmpty() ? "" : " " + r.error())
          .append(" | ")
          .append(r.generated())
          .append(" | ")
          .append(r.valid())
          .append(" | ")
          .append(r.verified())
          .append(" | ")
          .append(r.regenerated() ? "yes" : "")
          .append(" | ")
          .append(r.questions())
          .append(" | ")
          .append(r.types())
          .append(" | ")
          .append(String.format("%.1f", r.ms() / 1000.0))
          .append(" |\n");
    }
    return b.toString();
  }
}
