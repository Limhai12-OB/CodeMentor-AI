package com.codementor.explanation.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.codementor.analysis.CodeFacts;
import com.codementor.support.AbstractFixtureIT;
import com.codementor.support.FakeOllama;
import com.codementor.support.FakeOllama.ChatScript;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;

/**
 * P6-05/P6-06 with a stub model: SSE event order, citation filtering (AC-DD-03), sections, cache
 * hit and regeneration, sensitive files (AC-DD-05) and Stop within 2 s (AC-DD-06).
 */
class ExplanationIT extends AbstractFixtureIT {

  static final FakeOllama OLLAMA = new FakeOllama();

  @org.springframework.beans.factory.annotation.Autowired
  org.springframework.jdbc.core.simple.JdbcClient jdbc;

  static UUID project;

  @Autowired CodeFacts code;

  record Event(String name, JsonNode data) {}

  static final String SECTIONS =
      """
      ## Purpose
      Adds a pet to an owner and saves it [E1].
      ## How it works
      1. Looks up the owner [E1:25-25] and saves through the repository.
      2. Invented proof [spring-petshop/src/Fake.java:1-3] and [E99] and {{cite:%s:1-2}}.
      ## Concepts
      - **Transactions**: all-or-nothing database work.
      ## Watch out for
      - The owner must exist.
      """;

  @AfterAll
  static void stop() {
    OLLAMA.close();
  }

  @BeforeEach
  void setUp() throws Exception {
    if (project != null) return;
    OLLAMA.resetModels();
    HttpResponse<String> put =
        send("PUT", "/api/v1/ai/connection", "{\"baseUrl\":\"" + OLLAMA.url() + "\"}", Map.of());
    assertThat(put.statusCode()).as(put.body()).isEqualTo(200);
    project =
        importAndAwait(
            zipFixture(
                "spring-petshop",
                Map.of(
                    ".env",
                    "DB_PASSWORD=not-a-real-secret-0042\n",
                    // AWS's documented example key: masked everywhere (AC-IMP-09, AI leg).
                    "src/main/java/com/acme/petshop/config/ApiKeys.java",
                    "package com.acme.petshop.config;\n\npublic class ApiKeys {\n  static final String KEY = \"AKIAIOSFODNN7EXAMPLE\";\n}\n")));
  }

  UUID symbol(String contains) {
    return code.symbols(project).stream()
        .filter(s -> s.qualifiedName().contains(contains))
        .findFirst()
        .orElseThrow()
        .id();
  }

  String body(String targetJson, String depth, boolean regenerate) {
    return "{\"target\":"
        + targetJson
        + ",\"depth\":\""
        + depth
        + "\",\"regenerate\":"
        + regenerate
        + "}";
  }

  List<Event> stream(String body) throws Exception {
    HttpResponse<String> r =
        send(
            "POST",
            "/api/v1/projects/" + project + "/explanations",
            body,
            Map.of("Accept", "text/event-stream"));
    assertThat(r.statusCode()).as(r.body()).isEqualTo(200);
    return parse(r.body());
  }

  List<Event> parse(String sse) throws Exception {
    List<Event> out = new ArrayList<>();
    for (String block : sse.split("\n\n")) {
      String name = null;
      StringBuilder data = new StringBuilder();
      for (String line : block.split("\n")) {
        if (line.startsWith("event:")) name = line.substring(6).strip();
        else if (line.startsWith("data:")) data.append(line.substring(5));
      }
      if (name != null) out.add(new Event(name, json.readTree(data.toString())));
    }
    return out;
  }

  @Test
  void explainsASymbolWithValidatedCitationsThenServesItFromTheCache() throws Exception {
    UUID addPet = symbol("PetService#addPet(");
    String target = "{\"type\":\"SYMBOL\",\"symbolId\":\"" + addPet + "\"}";
    OLLAMA.enqueueChat(ChatScript.ok(null, SECTIONS.formatted(UUID.randomUUID())));
    int chatsBefore = OLLAMA.requests("/api/chat").size();

    List<Event> events = stream(body(target, "BEGINNER", false));
    assertThat(events.getFirst().name()).isEqualTo("meta");
    assertThat(events.getLast().name()).isEqualTo("done");
    assertThat(events)
        .extracting(Event::name)
        .isSubsetOf("meta", "delta", "done", "thinking", "queue", "loading");
    JsonNode meta = events.getFirst().data();
    assertThat(meta.path("cached").asBoolean()).isFalse();
    assertThat(meta.path("generationId").asString()).isNotBlank();
    assertThat(meta.path("evidence").get(0).path("id").asString()).isEqualTo("E1");
    assertThat(meta.path("relatedCode").toString()).contains("\"name\":\"find\"");
    assertThat(meta.path("limitedEvidence").asBoolean()).isFalse();

    StringBuilder streamed = new StringBuilder();
    events.stream()
        .filter(e -> e.name().equals("delta"))
        .forEach(e -> streamed.append(e.data().path("text").asString()));
    JsonNode done = events.getLast().data();
    String markdown = done.path("markdown").asString();
    // Only validated markers reach the client, both while streaming and in the final answer.
    assertThat(streamed.toString()).isEqualTo(markdown);
    assertThat(markdown)
        .contains("{{cite:")
        .doesNotContain("Fake.java")
        .doesNotContain("E99")
        .doesNotContain("[E1");
    assertThat(done.path("citations").size()).isEqualTo(2);
    assertThat(done.path("citations").get(0).path("path").asString()).endsWith("PetService.java");
    assertThat(done.path("outcome").asString()).isEqualTo("OK");
    assertThat(OLLAMA.requests("/api/chat")).hasSize(chatsBefore + 1);
    // The prompt carried the evidence and the learner level.
    JsonNode request = OLLAMA.requests("/api/chat").getLast();
    assertThat(request.toString()).contains("<evidence id=\\\"E1\\\"").contains("beginner learner");

    // Cache hit: meta (cached) + done, same id, no model call.
    List<Event> again = stream(body(target, "BEGINNER", false));
    assertThat(again).extracting(Event::name).containsExactly("meta", "done");
    assertThat(again.getFirst().data().path("cached").asBoolean()).isTrue();
    assertThat(again.getFirst().data().path("stale").asBoolean()).isFalse();
    assertThat(again.getLast().data().path("id").asString()).isEqualTo(done.path("id").asString());
    assertThat(OLLAMA.requests("/api/chat")).hasSize(chatsBefore + 1);
    // P9-02: both requests are learning history, the generated one and the cache hit.
    assertThat(
            jdbc.sql(
                    "SELECT type || ':' || (payload->>'cached') || ':' || (payload->>'targetType') FROM learning_event WHERE ref_id = :id ORDER BY created_at, id")
                .param("id", UUID.fromString(done.path("id").asString()))
                .query(String.class)
                .list())
        .containsExactly("EXPLANATION_REQUESTED:false:SYMBOL", "EXPLANATION_REQUESTED:true:SYMBOL");

    // Stored and readable.
    JsonNode stored =
        getJson("/api/v1/projects/" + project + "/explanations/" + done.path("id").asString());
    assertThat(stored.path("markdown").asString()).isEqualTo(markdown);
    assertThat(stored.path("stopped").asBoolean()).isFalse();

    // Regenerate calls the model again and replaces the cache entry.
    OLLAMA.enqueueChat(
        ChatScript.ok(
            null, SECTIONS.formatted(UUID.randomUUID()).replace("Adds a pet", "Registers a pet")));
    List<Event> regenerated = stream(body(target, "BEGINNER", true));
    assertThat(regenerated.getLast().data().path("markdown").asString())
        .contains("Registers a pet");
    assertThat(OLLAMA.requests("/api/chat")).hasSize(chatsBefore + 2);
  }

  @Test
  void theOverviewNarrativeIsGeneratedFromFactsAndReadmeThenCached() throws Exception {
    String api = "/api/v1/projects/" + project + "/overview/narrative";
    assertThat(send("GET", api, "", Map.of()).statusCode()).isEqualTo(404);
    OLLAMA.enqueueChat(
        ChatScript.ok(
            null,
            "## What this project is\nA pet shop backend [E1].\n## How it is organised\nWeb, service and repository layers.\n## Where to start\nThe application class [E2]."));
    HttpResponse<String> r = send("POST", api, "{}", Map.of("Accept", "text/event-stream"));
    List<Event> events = parse(r.body());
    JsonNode meta = events.getFirst().data();
    assertThat(meta.path("evidence").get(0).path("path").asString())
        .isEqualTo("spring-petshop/README.md");
    assertThat(meta.path("evidence").toString()).contains("entry point");
    JsonNode done = events.getLast().data();
    assertThat(done.path("outcome").asString()).isEqualTo("OK");
    assertThat(done.path("citations").size()).isEqualTo(2);
    // The prompt holds only deterministic facts (technologies, modules, entry points).
    assertThat(OLLAMA.requests("/api/chat").getLast().toString())
        .contains("\\\"technologies\\\"")
        .contains("\\\"entryPoints\\\"");

    JsonNode stored = getJson(api);
    assertThat(stored.path("markdown").asString()).isEqualTo(done.path("markdown").asString());
    List<Event> again =
        parse(send("POST", api, "{}", Map.of("Accept", "text/event-stream")).body());
    assertThat(again).extracting(Event::name).containsExactly("meta", "done");
  }

  @Test
  void withOllamaDownTheNarrativeReportsAiUnavailableAndTheOverviewStillWorks() throws Exception {
    OLLAMA.setDown(true);
    try {
      List<Event> events =
          parse(
              send(
                      "POST",
                      "/api/v1/projects/" + project + "/overview/narrative",
                      "{\"regenerate\":true}",
                      Map.of("Accept", "text/event-stream"))
                  .body());
      assertThat(events.getLast().name()).isEqualTo("error");
      assertThat(events.getLast().data().path("code").asString()).isEqualTo("AI_UNAVAILABLE");
      assertThat(
              send("GET", "/api/v1/projects/" + project + "/overview", "", Map.of()).statusCode())
          .isEqualTo(200);
    } finally {
      OLLAMA.setDown(false);
    }
  }

  @Test
  void aConceptQuickExplanationIsShortAndGrounded() throws Exception {
    OLLAMA.enqueueChat(
        ChatScript.ok(
            null,
            "A repository hides database access. This project has one for pets [E1] and [E42]."));
    HttpResponse<String> r =
        send(
            "POST",
            "/api/v1/projects/" + project + "/concepts/explain",
            "{\"concept\":\"repository\"}",
            Map.of());
    assertThat(r.statusCode()).as(r.body()).isEqualTo(200);
    JsonNode body = json.readTree(r.body());
    assertThat(body.path("concept").asString()).isEqualTo("repository");
    assertThat(body.path("markdown").asString()).contains("{{cite:").doesNotContain("E42");
    assertThat(body.path("citations").size()).isEqualTo(1);
    assertThat(body.path("topicId").isNull()).isTrue();
  }

  @Test
  void aMissingSectionIsReportedAsIncomplete() throws Exception {
    OLLAMA.enqueueChat(ChatScript.ok(null, "## Purpose\nOnly a purpose [E1]."));
    String target =
        "{\"type\":\"RANGE\",\"path\":\"spring-petshop/src/main/java/com/acme/petshop/service/PetService.java\",\"startLine\":25,\"endLine\":27}";
    List<Event> events = stream(body(target, "ADVANCED", true));
    assertThat(events.getLast().name()).isEqualTo("done");
    assertThat(events.getLast().data().path("outcome").asString()).isEqualTo("INCOMPLETE");
  }

  @Test
  void anEmptyAnswerIsAnErrorNotAnAnswer() throws Exception {
    // G6 finding: an always-reasoning model can return only reasoning and no content.
    OLLAMA.enqueueChat(ChatScript.ok("Let me think about this method for a long time...", ""));
    String target = "{\"type\":\"SYMBOL\",\"symbolId\":\"" + symbol("PetService#petsOf(") + "\"}";
    List<Event> events = stream(body(target, "ADVANCED", true));
    assertThat(events).extracting(Event::name).doesNotContain("done");
    assertThat(events.getLast().name()).isEqualTo("error");
    assertThat(events.getLast().data().path("code").asString()).isEqualTo("INVALID_OUTPUT");
    assertThat(events.getLast().data().path("hint").asString()).contains("non-reasoning model");
  }

  @Test
  void secretsInOrdinaryFilesReachTheModelOnlyMasked_AC_IMP_09() throws Exception {
    OLLAMA.enqueueChat(ChatScript.ok(null, SECTIONS.formatted(UUID.randomUUID())));
    int before = OLLAMA.requests("/api/chat").size();
    stream(
        body(
            "{\"type\":\"FILE\",\"path\":\"spring-petshop/src/main/java/com/acme/petshop/config/ApiKeys.java\"}",
            "BEGINNER",
            true));
    String prompt =
        OLLAMA
            .requests("/api/chat")
            .subList(before, OLLAMA.requests("/api/chat").size())
            .toString();
    assertThat(prompt).contains("ApiKeys").contains("«masked:AWS_ACCESS_KEY»");
    assertThat(prompt)
        .doesNotContain("AKIAIOSFODNN7EXAMPLE")
        .doesNotContain("not-a-real-secret-0042");
    // Nothing sent to the embedding endpoint carries the secrets either.
    assertThat(OLLAMA.requests("/api/embed").toString())
        .doesNotContain("AKIAIOSFODNN7EXAMPLE")
        .doesNotContain("not-a-real-secret-0042");
  }

  @Test
  void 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_E7() throws Exception {
    UUID addPet = symbol("PetService#addPet(");
    String target = "{\"type\":\"SYMBOL\",\"symbolId\":\"" + addPet + "\"}";
    OLLAMA.unloadAll();
    OLLAMA.enqueueChat(ChatScript.ok(null, SECTIONS.formatted(UUID.randomUUID())));
    List<Event> cold = stream(body(target, "ADVANCED", true));
    Event loading = cold.stream().filter(e -> e.name().equals("loading")).findFirst().orElseThrow();
    assertThat(loading.data().path("model").asString())
        .isEqualTo(cold.getFirst().data().path("model").asString());
    assertThat(cold.stream().map(Event::name).toList().indexOf("loading"))
        .isEqualTo(1); // right after meta
    // Now the model is in memory: no loading notice.
    OLLAMA.enqueueChat(ChatScript.ok(null, SECTIONS.formatted(UUID.randomUUID())));
    assertThat(stream(body(target, "ADVANCED", true)))
        .extracting(Event::name)
        .doesNotContain("loading");
  }

  @Test
  void sensitiveFilesAreRefusedBeforeStreaming() throws Exception {
    HttpResponse<String> r =
        send(
            "POST",
            "/api/v1/projects/" + project + "/explanations",
            body("{\"type\":\"FILE\",\"path\":\"spring-petshop/.env\"}", "BEGINNER", false),
            Map.of("Accept", "text/event-stream"));
    assertThat(r.statusCode()).isEqualTo(409);
    assertThat(r.body()).contains("FILE_SENSITIVE");
  }

  @Test
  void modelErrorsArriveAsAnErrorEvent() throws Exception {
    OLLAMA.enqueueChat(
        ChatScript.httpError(500, "{\"error\":\"boom\"}"),
        ChatScript.httpError(500, "{\"error\":\"boom\"}"));
    String target = "{\"type\":\"SYMBOL\",\"symbolId\":\"" + symbol("PetService#petsOf(") + "\"}";
    List<Event> events = stream(body(target, "INTERMEDIATE", true));
    assertThat(events.getLast().name()).isEqualTo("error");
    assertThat(events.getLast().data().path("code").asString()).isEqualTo("AI_ERROR");
  }

  @Test
  void stopEndsTheStreamWithinTwoSecondsAndKeepsThePartialAnswer() throws Exception {
    // ~200 chunks at 100 ms each: about 20 s if not stopped.
    OLLAMA.enqueueChat(ChatScript.ok(null, "## Purpose\n" + "word ".repeat(160)).slow(100));
    String target = "{\"type\":\"SYMBOL\",\"symbolId\":\"" + symbol("OwnerService") + "\"}";
    HttpRequest req =
        HttpRequest.newBuilder(url("/api/v1/projects/" + project + "/explanations"))
            .header("Content-Type", "application/json")
            .header("Accept", "text/event-stream")
            .header("X-CodeMentor-Client", "web")
            .POST(HttpRequest.BodyPublishers.ofString(body(target, "BEGINNER", true)))
            .build();
    HttpResponse<java.io.InputStream> r = http.send(req, HttpResponse.BodyHandlers.ofInputStream());
    assertThat(r.statusCode()).isEqualTo(200);
    StringBuilder all = new StringBuilder();
    String generationId = null;
    long stopAt = 0;
    int deltas = 0;
    try (BufferedReader in =
        new BufferedReader(new InputStreamReader(r.body(), StandardCharsets.UTF_8))) {
      String line;
      String event = null;
      while ((line = in.readLine()) != null) {
        all.append(line).append('\n');
        if (line.startsWith("event:")) event = line.substring(6).strip();
        if (line.startsWith("data:") && "meta".equals(event)) {
          generationId = json.readTree(line.substring(5)).path("generationId").asString();
        }
        if (line.startsWith("data:")
            && "delta".equals(event)
            && ++deltas == 3
            && generationId != null) {
          stopAt = System.currentTimeMillis();
          assertThat(
                  send("POST", "/api/v1/generations/" + generationId + "/cancel", "{}", Map.of())
                      .statusCode())
              .isEqualTo(202);
        }
      }
    }
    long took = System.currentTimeMillis() - stopAt;
    assertThat(stopAt).isPositive();
    assertThat(took).as("stream ended %d ms after Stop", took).isLessThanOrEqualTo(2000);
    List<Event> events = parse(all.toString());
    JsonNode done = events.getLast().data();
    assertThat(events.getLast().name()).isEqualTo("done");
    assertThat(done.path("outcome").asString()).isEqualTo("STOPPED");
    assertThat(done.path("markdown").asString()).startsWith("## Purpose");
    JsonNode stored =
        getJson("/api/v1/projects/" + project + "/explanations/" + done.path("id").asString());
    assertThat(stored.path("stopped").asBoolean()).isTrue();
  }
}
