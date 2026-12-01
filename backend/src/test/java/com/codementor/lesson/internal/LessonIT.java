package com.codementor.lesson.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.codementor.support.AbstractFixtureIT;
import com.codementor.support.FakeOllama;
import com.codementor.support.FakeOllama.ChatScript;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.JsonNode;

/**
 * P7-04/06/08/10 with a stub model (AC-LP-05/06): verbatim excerpts, sections, versions that keep
 * the previous lesson on failure, regeneration of a lesson without code, add-ons, progress.
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class LessonIT extends AbstractFixtureIT {

  static final FakeOllama OLLAMA = new FakeOllama();
  static UUID project;
  static UUID topic; // spring.tx: anchored to PetService#addPet
  static int anchorStart;

  @Autowired JdbcClient jdbc;

  record Event(String name, JsonNode data) {}

  @AfterAll
  static void stop() {
    OLLAMA.close();
  }

  @BeforeEach
  void setUp() throws Exception {
    if (project != null) return;
    OLLAMA.resetModels();
    assertThat(
            send("PUT", "/api/v1/ai/connection", "{\"baseUrl\":\"" + OLLAMA.url() + "\"}", Map.of())
                .statusCode())
        .isEqualTo(200);
    prefetch(false);
    project = importFixture("spring-petshop");
    // A small path: one module, two topics (spring.tx anchored to PetService, then
    // spring.data.repository).
    OLLAMA.enqueueChat(
        ChatScript.ok(
            null,
            "{\"modules\": [{\"title\": \"Persistence\", \"summary\": \"Data.\", \"concepts\": [\"spring.tx\", \"spring.data.repository\"]}]}"));
    OLLAMA.setDefaultChat(
        ChatScript.ok(
            null,
            "{\"topics\": ["
                + "{\"concept\": \"spring.tx\", \"title\": \"Transactions in PetService\", \"description\": \"d\", \"objectives\": [\"Explain transactions\", \"Identify @Transactional\"], \"difficulty\": \"intermediate\", \"estMinutes\": 15, \"prerequisites\": [], \"anchors\": []},"
                + "{\"concept\": \"spring.data.repository\", \"title\": \"Repositories\", \"description\": \"d\", \"objectives\": [\"Explain repositories\", \"Identify PetRepository\"], \"difficulty\": \"beginner\", \"estMinutes\": 10, \"prerequisites\": [], \"anchors\": []}]}"));
    send(
        "PUT",
        "/api/v1/projects/" + project + "/learner-profile",
        "{\"level\":\"INTERMEDIATE\",\"familiarity\":[],\"focusPaths\":[]}",
        Map.of());
    HttpResponse<String> r =
        send("POST", "/api/v1/projects/" + project + "/learning-paths", "{}", Map.of());
    assertThat(r.statusCode()).as(r.body()).isEqualTo(202);
    awaitJob(json.readTree(r.body()).path("job").path("id").asString(), "SUCCEEDED");
    OLLAMA.setDefaultChat(ChatScript.ok(null, "OK"));
    JsonNode path = getJson("/api/v1/projects/" + project + "/learning-paths/active");
    for (JsonNode m : path.path("modules")) {
      for (JsonNode t : m.path("topics")) {
        if (t.path("title").asString().startsWith("Transactions"))
          topic = UUID.fromString(t.path("id").asString());
      }
    }
    JsonNode view = getJson("/api/v1/topics/" + topic);
    anchorStart = view.path("anchors").get(0).path("startLine").asInt();
  }

  void prefetch(boolean on) throws Exception {
    HttpResponse<String> r =
        send(
            "PUT",
            "/api/v1/ai/runtime",
            "{\"memoryMode\":\"BALANCED\",\"keepAlive\":\"5m\",\"memoryCeilingBytes\":8053063680,\"maxConcurrentGenerations\":1,"
                + "\"thinkingAllowanceTokens\":1024,\"warmOnOpen\":false,\"prefetchNextLesson\":"
                + on
                + ",\"showThinking\":false,\"coachNotesEnabled\":false}",
            Map.of());
    assertThat(r.statusCode()).as(r.body()).isEqualTo(200);
  }

  static String lesson(String excerpt, boolean withChecks) {
    return "## The concept\nA transaction groups database work so it all succeeds or nothing does.\n"
        + "## Why it exists in this project\nAdding a pet changes the owner and the pet together [E1].\n"
        + "## How this project implements it\nThe service method is transactional:\n"
        + excerpt
        + "\n"
        + "## Step-by-step walkthrough\n1. The owner is loaded [E1].\n2. The pet is saved [E1].\n"
        + "## Real-world analogy\nLike a bank transfer: both accounts change or neither does. It stops matching because nothing is money.\n"
        + "## Common mistakes\n- Calling the method from the same class bypasses the proxy [E1].\n"
        + "## Summary\n- All or nothing.\n- Declared with an annotation.\n"
        + (withChecks
            ? "## Check yourself\nQ: What does @Transactional do here?\nA: It wraps addPet in one transaction [E1].\n"
            : "");
  }

  List<Event> stream(String body) throws Exception {
    HttpResponse<String> r =
        send(
            "POST",
            "/api/v1/topics/" + topic + "/lesson",
            body,
            Map.of("Accept", "text/event-stream"));
    assertThat(r.statusCode()).as(r.body()).isEqualTo(200);
    List<Event> out = new ArrayList<>();
    for (String block : r.body().split("\n\n")) {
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
  @Order(1)
  void aLessonTeachesFromTheAnchorsWithVerbatimCode_AC_LP_05() throws Exception {
    assertThat(send("GET", "/api/v1/topics/" + topic + "/lesson", "", Map.of()).statusCode())
        .isEqualTo(404);
    String excerpt = "{{excerpt:E1:" + anchorStart + "-" + (anchorStart + 2) + "}}";
    OLLAMA.enqueueChat(ChatScript.ok(null, lesson(excerpt, true)));
    List<Event> events = stream("{}");
    assertThat(events.getFirst().name()).isEqualTo("meta");
    assertThat(events.getFirst().data().path("evidence").get(0).path("retrievedVia").asString())
        .isEqualTo("anchor");
    JsonNode done = events.getLast().data();
    assertThat(events.getLast().name()).as(done.toString()).isEqualTo("done");
    assertThat(done.path("outcome").asString()).isEqualTo("OK");
    String markdown = done.path("markdown").asString();
    // The code shown is the project's own, verbatim, followed by its citation; the placeholder is
    // gone.
    assertThat(markdown)
        .contains("```java\n")
        .contains("@Transactional")
        .contains("{{cite:")
        .doesNotContain("{{excerpt:");
    // The prompt asked for placeholders, not copied code.
    assertThat(OLLAMA.requests("/api/chat").getLast().toString())
        .contains("{{excerpt:E#:start-end}}");

    JsonNode view = getJson("/api/v1/topics/" + topic + "/lesson");
    assertThat(view.path("version").asInt()).isEqualTo(1);
    assertThat(view.path("depth").asString()).isEqualTo("INTERMEDIATE");
    assertThat(view.path("sections").path("concept").asString()).startsWith("A transaction groups");
    assertThat(view.path("sections").path("knowledgeChecks").get(0).path("question").asString())
        .isEqualTo("What does @Transactional do here?");
    assertThat(view.path("references").toString())
        .contains("\"EXCERPT\"")
        .contains("\"ANCHOR\"")
        .contains("\"CITATION\"");
    assertThat(view.path("stale").asBoolean()).isFalse();
    // The topic view knows the lesson exists (LessonStates SPI).
    assertThat(getJson("/api/v1/topics/" + topic).path("lesson").path("exists").asBoolean())
        .isTrue();
  }

  @Test
  @Order(2)
  void theSavedLessonIsReplayedWithoutAModelCall() throws Exception {
    int before = OLLAMA.requests("/api/chat").size();
    List<Event> events = stream("{}");
    assertThat(events).extracting(Event::name).containsExactly("meta", "done");
    assertThat(events.getFirst().data().path("cached").asBoolean()).isTrue();
    assertThat(events.getLast().data().path("version").asInt()).isEqualTo(1);
    assertThat(OLLAMA.requests("/api/chat")).hasSize(before);
  }

  @Test
  @Order(3)
  void aFailedRegenerationKeepsThePreviousLesson_FR_060() throws Exception {
    // Missing required sections, and the one retry fails too.
    OLLAMA.enqueueChat(
        ChatScript.ok(null, "## The concept\nOnly this."),
        ChatScript.ok(null, "Still nothing useful."));
    List<Event> events = stream("{\"regenerate\":true}");
    assertThat(events.getLast().name()).isEqualTo("error");
    assertThat(events.getLast().data().path("code").asString()).isEqualTo("INVALID_OUTPUT");
    assertThat(events.getLast().data().path("detail").asString()).contains("missing sections");
    assertThat(getJson("/api/v1/topics/" + topic + "/lesson").path("version").asInt()).isEqualTo(1);
    assertThat(
            jdbc.sql("SELECT status FROM lesson WHERE topic_id = :t ORDER BY version")
                .param("t", topic)
                .query(String.class)
                .list())
        .containsExactly("READY", "FAILED");
  }

  @Test
  @Order(4)
  void aLessonWithoutProjectCodeIsRegeneratedOnceAndMissingPartsAreAdded() throws Exception {
    String excerpt = "{{excerpt:E1:" + anchorStart + "-" + (anchorStart + 1) + "}}";
    OLLAMA.enqueueChat(
        ChatScript.ok(
            null, lesson("(no code here)", true)), // first answer: no excerpt → one regeneration
        ChatScript.ok(
            null, lesson(excerpt, false)), // regeneration: good, but no self-check questions
        ChatScript.ok(
            null,
            "{\"analogy\": null, \"commonMistakes\": [], \"knowledgeChecks\": [{\"question\": \"Why is addPet transactional?\", \"answer\": \"Two writes must succeed together.\"}]}"));
    List<Event> events = stream("{\"regenerate\":true,\"depth\":\"BEGINNER\"}");
    assertThat(events.getLast().name()).as(events.getLast().data().toString()).isEqualTo("done");
    assertThat(events.getLast().data().path("version").asInt()).isEqualTo(3);
    JsonNode view = getJson("/api/v1/topics/" + topic + "/lesson");
    assertThat(view.path("version").asInt()).isEqualTo(3);
    assertThat(view.path("depth").asString()).isEqualTo("BEGINNER");
    assertThat(view.path("sections").path("knowledgeChecks").get(0).path("question").asString())
        .isEqualTo("Why is addPet transactional?");
    assertThat(
            jdbc.sql("SELECT status FROM lesson WHERE topic_id = :t ORDER BY version")
                .param("t", topic)
                .query(String.class)
                .list())
        .containsExactly("SUPERSEDED", "FAILED", "READY");
  }

  @Test
  @Order(5)
  void viewingAndCompletingMoveTheTopicForward_P7_08() throws Exception {
    assertThat(
            send("POST", "/api/v1/topics/" + topic + "/lesson/viewed", "", Map.of()).statusCode())
        .isEqualTo(204);
    assertThat(getJson("/api/v1/topics/" + topic).path("status").asString())
        .isEqualTo("IN_PROGRESS");
    JsonNode done =
        json.readTree(
            send("POST", "/api/v1/topics/" + topic + "/lesson/complete", "", Map.of()).body());
    assertThat(done.path("status").asString()).isEqualTo("COMPLETED");
    // Viewing again never moves a completed topic back.
    send("POST", "/api/v1/topics/" + topic + "/lesson/viewed", "", Map.of());
    assertThat(getJson("/api/v1/topics/" + topic).path("status").asString()).isEqualTo("COMPLETED");
    // P9-02: opening and finishing are history, pointing at the lesson; status changes only once
    // each (the second view doesn't move a completed topic back, so it isn't a status change).
    assertThat(
            jdbc.sql(
                    "SELECT type || ':' || ref_type FROM learning_event WHERE topic_id = :t ORDER BY created_at, id")
                .param("t", topic)
                .query(String.class)
                .list())
        .containsExactly(
            "TOPIC_STATUS_CHANGED:TOPIC",
            "LESSON_OPENED:LESSON",
            "TOPIC_STATUS_CHANGED:TOPIC",
            "LESSON_COMPLETED:LESSON",
            "LESSON_OPENED:LESSON");
    JsonNode list = getJson("/api/v1/projects/" + project + "/lessons");
    assertThat(list)
        .extracting(i ->
            i.path("topicTitle").asString()
                + "="
                + i.path("lessonStatus").asString()
                + "/"
                + i.path("topicStatus").asString())
        .contains("Transactions in PetService=READY/COMPLETED", "Repositories=NONE/NOT_STARTED");
  }

  @Test
  @Order(6)
  void afterALessonTheNextOneIsPrefetchedInTheBackground_P7_05() throws Exception {
    prefetch(true);
    try {
      String excerpt = "{{excerpt:E1:" + anchorStart + "-" + (anchorStart + 1) + "}}";
      OLLAMA.enqueueChat(ChatScript.ok(null, lesson(excerpt, true)));
      // The next topic in path order that isn't completed or skipped (as the server picks it).
      List<JsonNode> ordered = new ArrayList<>();
      for (JsonNode m :
          getJson("/api/v1/projects/" + project + "/learning-paths/active").path("modules")) {
        for (JsonNode t : m.path("topics")) ordered.add(t);
      }
      JsonNode next = null;
      boolean after = false;
      for (JsonNode t : ordered) {
        String st = t.path("status").asString();
        if (after && next == null && !st.equals("COMPLETED") && !st.equals("SKIPPED")) next = t;
        if (t.path("id").asString().equals(topic.toString())) after = true;
      }
      assertThat(next).as("a next topic").isNotNull();
      UUID nextId = UUID.fromString(next.path("id").asString());
      JsonNode anchors = getJson("/api/v1/topics/" + nextId).path("anchors");
      int nextStart = anchors.isEmpty() ? 1 : anchors.get(0).path("startLine").asInt();
      OLLAMA.setDefaultChat(
          ChatScript.ok(null, lesson("{{excerpt:E1:" + nextStart + "-" + nextStart + "}}", true)));
      assertThat(stream("{\"regenerate\":true}").getLast().name()).isEqualTo("done");
      long deadline = System.currentTimeMillis() + Duration.ofSeconds(20).toMillis();
      while (System.currentTimeMillis() < deadline
          && send("GET", "/api/v1/topics/" + nextId + "/lesson", "", Map.of()).statusCode()
              != 200) {
        Thread.sleep(200);
      }
      assertThat(getJson("/api/v1/topics/" + nextId + "/lesson").path("version").asInt())
          .isEqualTo(1);
      // It ran as a background job.
      assertThat(
              jdbc.sql(
                      "SELECT count(*) FROM job WHERE type = 'GENERATE_LESSON_PREFETCH' AND status = 'SUCCEEDED'")
                  .query(Long.class)
                  .single())
          .isGreaterThanOrEqualTo(1L);
    } finally {
      OLLAMA.setDefaultChat(ChatScript.ok(null, "OK"));
      prefetch(false);
    }
  }

  @Test
  @Order(7)
  void aPrefetchYieldsAsSoonAsAnInteractiveRequestArrives_P7_05() throws Exception {
    prefetch(true);
    try {
      // Forget the prefetched lesson so the next topic is prefetched again.
      jdbc.sql("DELETE FROM lesson WHERE topic_id <> :t").param("t", topic).update();
      // The prefetch answers slowly (~20 s if left alone).
      OLLAMA.setDefaultChat(
          ChatScript.ok(null, "## The concept\n" + "word ".repeat(200)).slow(100));
      String excerpt = "{{excerpt:E1:" + anchorStart + "-" + (anchorStart + 1) + "}}";
      OLLAMA.enqueueChat(ChatScript.ok(null, lesson(excerpt, true)));
      assertThat(stream("{\"regenerate\":true}").getLast().name()).isEqualTo("done");
      String jobId = null;
      long deadline = System.currentTimeMillis() + 10_000;
      while (jobId == null && System.currentTimeMillis() < deadline) {
        jobId =
            jdbc.sql(
                    "SELECT id::text FROM job WHERE type = 'GENERATE_LESSON_PREFETCH' AND status = 'RUNNING'")
                .query(String.class)
                .optional()
                .orElse(null);
        Thread.sleep(100);
      }
      assertThat(jobId).as("a running prefetch").isNotNull();
      Thread.sleep(500); // let it stream a little
      // An interactive request (an explanation) arrives: the prefetch must make room at once.
      OLLAMA.enqueueChat(
          ChatScript.ok(
              null,
              "## Purpose\nAdds pets [E1].\n## How it works\n1. x\n## Concepts\n- **A**: b\n## Watch out for\n- c"));
      UUID symbol =
          jdbc.sql(
                  "SELECT id FROM symbol WHERE project_id = :p AND qualified_name LIKE '%PetService#addPet(%'")
              .param("p", project)
              .query(UUID.class)
              .single();
      long start = System.currentTimeMillis();
      HttpResponse<String> r =
          send(
              "POST",
              "/api/v1/projects/" + project + "/explanations",
              "{\"target\":{\"type\":\"SYMBOL\",\"symbolId\":\""
                  + symbol
                  + "\"},\"depth\":\"BEGINNER\",\"regenerate\":true}",
              Map.of("Accept", "text/event-stream"));
      long took = System.currentTimeMillis() - start;
      assertThat(r.body()).contains("event:done");
      assertThat(took).as("the explanation waited %d ms", took).isLessThan(5_000);
      JsonNode job = awaitJob(jobId, "SUCCEEDED");
      assertThat(job.path("message").asString())
          .isEqualTo("Stopped to make room for an interactive request");
      assertThat(
              jdbc.sql("SELECT count(*) FROM lesson WHERE topic_id <> :t AND status = 'READY'")
                  .param("t", topic)
                  .query(Long.class)
                  .single())
          .isZero();
    } finally {
      OLLAMA.setDefaultChat(ChatScript.ok(null, "OK"));
      prefetch(false);
    }
  }
}
