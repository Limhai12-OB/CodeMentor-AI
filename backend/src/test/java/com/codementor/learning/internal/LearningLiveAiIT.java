package com.codementor.learning.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.codementor.support.AbstractFixtureIT;
import com.codementor.support.RetrievalEvaluation;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import tools.jackson.databind.JsonNode;

/**
 * Live learning-path generation with the routed lesson model (AI_EVALUATION.md §3; P5-14, gate G5).
 * Skipped unless {@code -Plive-ai}. Records per fixture: outcome, duration, modules/topics, how
 * many topics needed a General-concept label, and the deterministic repairs applied. Writes {@code
 * target/learning/live.md}. Uses the routing configured in AI settings (defaults unless changed);
 * {@code -Dlearning.model=…} reroutes LESSON_GENERATION for the run.
 */
@EnabledIfSystemProperty(named = "live-ai", matches = "true")
class LearningLiveAiIT extends AbstractFixtureIT {

  static final String URL = System.getProperty("ollama.url", "http://localhost:11434");

  @Test
  void generatePathsForFixtures() throws Exception {
    HttpResponse<String> put =
        send("PUT", "/api/v1/ai/connection", "{\"baseUrl\":\"" + URL + "\"}", Map.of());
    assertThat(put.statusCode()).as(put.body()).isEqualTo(200);
    String model = System.getProperty("learning.model", "");
    if (!model.isBlank()) {
      HttpResponse<String> route =
          send(
              "PUT",
              "/api/v1/ai/routing/LESSON_GENERATION",
              "{\"model\":\"" + model + "\"}",
              Map.of());
      assertThat(route.statusCode()).as(route.body()).isEqualTo(200);
    }
    StringBuilder report =
        new StringBuilder("## Learning path generation — live\n\n")
            .append(
                "| Fixture | Outcome | Duration | Model | Modules | Topics | General-concept topics | Repairs | Error |\n")
            .append("|---|---|---|---|---|---|---|---|---|\n");
    Map<String, Boolean> ok = new LinkedHashMap<>();
    StringBuilder failures = new StringBuilder();
    for (String fixture :
        System.getProperty("learning.fixtures", "spring-petshop,next-blog,express-todo")
            .split(",")) {
      UUID project = importFixture(fixture);
      send(
          "PUT",
          "/api/v1/projects/" + project + "/learner-profile",
          "{\"level\":\"BEGINNER\",\"familiarity\":[],\"goal\":\"Understand how this project works\",\"focusPaths\":[]}",
          Map.of());
      Instant start = Instant.now();
      HttpResponse<String> r =
          send("POST", "/api/v1/projects/" + project + "/learning-paths", "{}", Map.of());
      assertThat(r.statusCode()).as(r.body()).isEqualTo(202);
      String jobId = json.readTree(r.body()).path("job").path("id").asString();
      JsonNode job = awaitTerminal(jobId);
      Duration took = Duration.between(start, Instant.now());
      boolean succeeded = job.path("status").asString().equals("SUCCEEDED");
      ok.put(fixture, succeeded);
      if (!succeeded) {
        failures
            .append("\n### ")
            .append(fixture)
            .append(" — ")
            .append(job.path("stage").asString())
            .append("\n\n```\n")
            .append(job.path("error").toPrettyString())
            .append("\n```\n");
      }
      int modules = 0, topics = 0, general = 0;
      String usedModel = "";
      if (succeeded) {
        JsonNode path = getJson("/api/v1/projects/" + project + "/learning-paths/active");
        usedModel = path.path("model").asString();
        modules = path.path("modules").size();
        for (JsonNode m : path.path("modules")) {
          for (JsonNode t : m.path("topics")) {
            topics++;
            if (t.path("generalConcept").asBoolean()) general++;
          }
        }
      }
      report.append(
          String.format(
              java.util.Locale.ROOT,
              "| %s | %s | %d s | %s | %d | %d | %d | %d | %s |%n",
              fixture,
              job.path("status").asString(),
              took.toSeconds(),
              usedModel,
              modules,
              topics,
              general,
              job.path("counters").path("repairs").asInt(),
              job.path("error").path("code").asString("")));
    }
    report.append(failures);
    report.append("\nRun ").append(Instant.now()).append(" · Ollama ").append(URL).append('\n');
    RetrievalEvaluation.write(Path.of("target/learning/live.md"), report.toString());
    System.out.println(report);
  }

  private JsonNode awaitTerminal(String jobId) throws Exception {
    long deadline = System.currentTimeMillis() + Duration.ofMinutes(20).toMillis();
    JsonNode job = null;
    while (System.currentTimeMillis() < deadline) {
      job = getJson("/api/v1/jobs/" + jobId);
      String s = job.path("status").asString();
      if (s.equals("SUCCEEDED") || s.equals("FAILED") || s.equals("CANCELLED")) return job;
      Thread.sleep(2000);
    }
    throw new AssertionError("job did not finish: " + job);
  }
}
