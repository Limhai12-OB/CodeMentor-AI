package com.codementor.learning.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.codementor.support.AbstractFixtureIT;
import com.codementor.support.FakeOllama;
import com.codementor.support.FakeOllama.ChatScript;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
 * Learning paths end to end with scripted model answers (P5-01…P5-08; AC-LP-01…04, AC-LP-07,
 * NFR-013). The fake model's answers contain the kinds of mistakes small models make (unknown
 * concepts, duplicates, invented anchors, prerequisite cycles); the path must still satisfy every
 * invariant.
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class LearningIT extends AbstractFixtureIT {

  static final FakeOllama OLLAMA = new FakeOllama();
  static UUID project;
  static UUID firstPath;

  @Autowired JdbcClient jdbc;
  @Autowired CandidateBuilder candidateBuilder;

  /** Outline: an unknown concept and a duplicate the validator must handle. */
  static final String OUTLINE =
      """
      {"modules": [
        {"title": "Persistence", "summary": "How data is stored.", "concepts": ["jpa.entity", "spring.data.repository", "jpa.relationship", "spring.tx"]},
        {"title": "Web layer", "summary": "Controllers and validation.", "concepts": ["spring.rest.controller", "spring.validation", "made.up.concept", "spring.tx"]},
        {"title": "Application", "summary": "Startup and services.", "concepts": ["spring.boot.app", "spring.di.constructor", "spring.service"]}
      ]}\
      """;

  /**
   * One answer for every module call: topics for many concepts, invented anchors, a cycle, a weak
   * objective.
   */
  static String topics() {
    List<String> items = new ArrayList<>();
    // At most 8 topics (the schema's per-module limit); concepts not listed here get deterministic
    // topics.
    for (String key :
        List.of(
            "java.basics",
            "http.basics",
            "jpa.entity",
            "spring.data.repository",
            "jpa.relationship",
            "spring.tx",
            "spring.rest.controller",
            "spring.validation")) {
      String prereq =
          switch (key) {
            case "spring.tx" -> "[\"spring.data.repository\"]";
            case "spring.data.repository" ->
                "[\"spring.tx\", \"jpa.entity\"]"; // cycle with spring.tx
            case "jpa.relationship" -> "[\"jpa.entity\", \"not.a.topic\"]";
            default -> "[]";
          };
      items.add(
          "{\"concept\": \""
              + key
              + "\", \"title\": \""
              + key
              + " in the petshop\", \"description\": \"About "
              + key
              + ".\", "
              + "\"objectives\": [\"Explain "
              + key
              + "\", \"Identify "
              + key
              + " in the code\", \"learn more\"], \"difficulty\": \"advanced\", "
              + "\"estMinutes\": 60, \"prerequisites\": "
              + prereq
              + ", \"anchors\": [\"src/FakeService.java\", \"A999\"]}");
    }
    return "{\"topics\": [" + String.join(",", items) + "]}";
  }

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
    project = importFixture("spring-petshop");
  }

  private String api(String p) {
    return "/api/v1/projects/" + project + p;
  }

  private JsonNode generate(boolean replace, String expectedJobStatus) throws Exception {
    HttpResponse<String> r =
        send("POST", api("/learning-paths"), "{\"replaceActive\": " + replace + "}", Map.of());
    assertThat(r.statusCode()).as(r.body()).isEqualTo(202);
    JsonNode started = json.readTree(r.body());
    awaitJob(started.path("job").path("id").asString(), expectedJobStatus);
    return started;
  }

  @Test
  @Order(1)
  void profileHasDefaultsAndIsUpserted() throws Exception {
    JsonNode defaults = getJson(api("/learner-profile"));
    assertThat(defaults.path("level").asString()).isEqualTo("INTERMEDIATE");
    List<String> detected = new ArrayList<>();
    defaults.path("detectedTechnologies").forEach(t -> detected.add(t.asString()));
    assertThat(detected).contains("Java", "Spring Boot", "Spring Data JPA");
    String body =
        """
        {"level": "BEGINNER", "goal": "Understand the backend",
         "familiarity": [{"technology": "Spring Boot", "rating": "COMFORTABLE"}, {"technology": "Spring Data JPA", "rating": "NONE"}],
         "focusPaths": ["spring-petshop/src/main/java/com/acme/petshop/service/", "../../etc"]}\
        """;
    HttpResponse<String> saved = send("PUT", api("/learner-profile"), body, Map.of());
    assertThat(saved.statusCode()).as(saved.body()).isEqualTo(200);
    JsonNode p = json.readTree(saved.body());
    assertThat(p.path("level").asString()).isEqualTo("BEGINNER");
    assertThat(p.path("focusPaths").size()).isEqualTo(1); // traversal-like path dropped
    assertThat(p.path("familiarity").size()).isEqualTo(2);
    assertThat(
            send("PUT", api("/learner-profile"), "{\"level\": \"EXPERT\"}", Map.of()).statusCode())
        .isEqualTo(400);
    assertThat(get(api("/learning-paths/active")).statusCode()).isEqualTo(404);
  }

  @Test
  @Order(2)
  void generatedPathSatisfiesEveryInvariant_AC_LP_01_to_04() throws Exception {
    OLLAMA.enqueueChat(ChatScript.ok(null, OUTLINE));
    OLLAMA.setDefaultChat(ChatScript.ok(null, topics()));
    JsonNode started = generate(false, "SUCCEEDED");
    firstPath = UUID.fromString(started.path("pathId").asString());

    // Candidates are deterministic facts (P5-03).
    List<String> keys =
        jdbc.sql(
                "SELECT concept_key FROM concept_candidate WHERE project_id = :p ORDER BY concept_key")
            .param("p", project)
            .query(String.class)
            .list();
    assertThat(keys)
        .contains(
            "jpa.entity",
            "jpa.relationship",
            "spring.data.repository",
            "spring.tx",
            "spring.rest.controller",
            "spring.validation",
            "spring.boot.app",
            "spring.di.constructor",
            "spring.service",
            "spring.exception-handling",
            "test.unit");

    JsonNode path = getJson(api("/learning-paths/active"));
    assertThat(path.path("id").asString()).isEqualTo(firstPath.toString());
    assertThat(path.path("status").asString()).isEqualTo("ACTIVE");
    List<String> modules = new ArrayList<>();
    path.path("modules").forEach(m -> modules.add(m.path("title").asString()));
    assertThat(modules.getFirst()).isEqualTo("Foundations"); // beginner: java.basics, http.basics
    assertThat(modules).contains("Persistence", "Web layer", "Application", "Additional topics");

    Set<String> seen = new HashSet<>();
    List<String> topicIds = new ArrayList<>();
    for (JsonNode m : path.path("modules")) {
      assertThat(m.path("topics").size()).isPositive();
      for (JsonNode t : m.path("topics")) {
        topicIds.add(t.path("id").asString());
        t.path("prerequisiteIds")
            .forEach(pre -> assertThat(seen).as("AC-LP-02 order").contains(pre.asString()));
        seen.add(t.path("id").asString());
        assertThat(t.path("estMinutes").asInt()).isBetween(5, 40);
      }
    }
    // AC-LP-01: objectives, difficulty, time, and a valid anchor or the General concept label on
    // every topic.
    for (String id : topicIds) {
      JsonNode topic = getJson("/api/v1/topics/" + id);
      assertThat(topic.path("objectives").size()).isBetween(2, 4);
      topic.path("objectives").forEach(o -> assertThat(o.asString()).doesNotStartWith("learn"));
      boolean general = topic.path("generalConcept").asBoolean();
      if (!general) {
        assertThat(topic.path("anchors").size()).isPositive();
        topic
            .path("anchors")
            .forEach(a -> {
              assertThat(a.path("valid").asBoolean()).isTrue();
              assertThat(a.path("path").asString()).doesNotContain("FakeService"); // AC-LP-04
            });
      }
    }
    // AC-LP-03: Spring Boot rated comfortable → Spring Boot topics optional; Spring Data JPA ones
    // not.
    assertThat(optional("spring.tx")).isTrue();
    assertThat(optional("spring.rest.controller")).isTrue();
    assertThat(optional("jpa.entity")).isFalse();
    // Difficulty clamped to prior ± 1 (BEGINNER prior, model said advanced).
    assertThat(difficulty("jpa.entity")).isEqualTo("INTERMEDIATE");
    // Recommended next: first open required topic whose prerequisites are met.
    assertThat(path.path("recommendedTopicId").isNull()).isFalse();
    assertThat(path.path("model").asString()).isEqualTo("gemma3:4b"); // G5 default
  }

  @Test
  @Order(3)
  void progressIsUpsertedAndFeedsRecommendations() throws Exception {
    JsonNode path = getJson(api("/learning-paths/active"));
    String first = path.path("modules").get(0).path("topics").get(0).path("id").asString();
    for (int i = 0; i < 2; i++) {
      HttpResponse<String> r =
          send(
              "PUT",
              "/api/v1/topics/" + first + "/progress",
              "{\"status\": \"COMPLETED\"}",
              Map.of());
      assertThat(r.statusCode()).as(r.body()).isEqualTo(200);
    }
    long rows =
        jdbc.sql("SELECT count(*) FROM topic_progress WHERE topic_id = CAST(:t AS uuid)")
            .param("t", first)
            .query(Long.class)
            .single();
    assertThat(rows).isEqualTo(1);
    JsonNode after = getJson(api("/learning-paths/active"));
    assertThat(after.path("completedTopics").asInt()).isEqualTo(1);
    assertThat(after.path("recommendedTopicId").asString()).isNotEqualTo(first);
    assertThat(
            send("PUT", "/api/v1/topics/" + first + "/progress", "{\"status\": \"DONE\"}", Map.of())
                .statusCode())
        .isEqualTo(400);
    assertThat(get("/api/v1/topics/" + UUID.randomUUID()).statusCode()).isEqualTo(404);
  }

  @Test
  @Order(4)
  void replacingThePathNeedsConfirmationAndArchivesTheOld_AC_LP_07() throws Exception {
    HttpResponse<String> refused = send("POST", api("/learning-paths"), "{}", Map.of());
    assertThat(refused.statusCode()).isEqualTo(409);
    assertThat(json.readTree(refused.body()).path("code").asString())
        .isEqualTo("CONFIRMATION_REQUIRED");

    OLLAMA.enqueueChat(ChatScript.ok(null, OUTLINE));
    JsonNode started = generate(true, "SUCCEEDED");
    UUID second = UUID.fromString(started.path("pathId").asString());
    assertThat(getJson(api("/learning-paths/active")).path("id").asString())
        .isEqualTo(second.toString());

    JsonNode old = getJson("/api/v1/learning-paths/" + firstPath);
    assertThat(old.path("status").asString()).isEqualTo("ARCHIVED");
    assertThat(old.path("completedTopics").asInt()).isEqualTo(1); // progress kept
    List<String> statuses = new ArrayList<>();
    getJson(api("/learning-paths")).forEach(p -> statuses.add(p.path("status").asString()));
    assertThat(statuses).containsExactly("ACTIVE", "ARCHIVED");
    String oldTopic = old.path("modules").get(0).path("topics").get(0).path("id").asString();
    assertThat(getJson("/api/v1/topics/" + oldTopic).path("readOnly").asBoolean()).isTrue();
    assertThat(
            send(
                    "PUT",
                    "/api/v1/topics/" + oldTopic + "/progress",
                    "{\"status\": \"SKIPPED\"}",
                    Map.of())
                .statusCode())
        .isEqualTo(409);
  }

  @Test
  @Order(5)
  void aFailedGenerationKeepsThePreviousPath_NFR_013() throws Exception {
    String before = getJson(api("/learning-paths/active")).path("id").asString();
    OLLAMA.setDefaultChat(ChatScript.ok(null, "this is not json"));
    JsonNode started = generate(true, "FAILED");
    assertThat(getJson(api("/learning-paths/active")).path("id").asString()).isEqualTo(before);
    String failed =
        jdbc.sql("SELECT status FROM learning_path WHERE id = CAST(:id AS uuid)")
            .param("id", started.path("pathId").asString())
            .query(String.class)
            .single();
    assertThat(failed).isEqualTo("FAILED");
    long modules =
        jdbc.sql("SELECT count(*) FROM learning_module WHERE path_id = CAST(:id AS uuid)")
            .param("id", started.path("pathId").asString())
            .query(Long.class)
            .single();
    assertThat(modules).isZero(); // no partial path
  }

  @Test
  @Order(7)
  void learningLinksFindTopicsByCodeAndConcept_P6_16() throws Exception {
    // The petshop path from order 4 is still active (order 5's failed generation kept it).
    String api = api("/learning-paths/active/topics/lookup");
    JsonNode active = getJson(api("/learning-paths/active"));
    JsonNode anchor = null;
    for (JsonNode m : active.path("modules")) {
      for (JsonNode t : m.path("topics")) {
        JsonNode view = getJson("/api/v1/topics/" + t.path("id").asString());
        if (anchor == null && !view.path("anchors").isEmpty()) anchor = view.path("anchors").get(0);
      }
    }
    assertThat(anchor).as("a topic with a code anchor").isNotNull();
    // By the file an anchor points at.
    JsonNode byFile =
        getJson(
            api
                + "?path="
                + java.net.URLEncoder.encode(
                    anchor.path("path").asString(), java.nio.charset.StandardCharsets.UTF_8));
    assertThat(byFile).isNotEmpty();
    assertThat(byFile.get(0).path("matchedBy").asString()).isIn("FILE", "SYMBOL");
    // By a concept name as an explanation writes it ("Transactions" → spring.tx via the catalogue
    // label).
    JsonNode byConcept = getJson(api + "?concept=Spring%20Data%20repositories");
    assertThat(byConcept).extracting(t -> t.path("matchedBy").asString()).contains("CONCEPT");
    // Nothing asked → nothing found; unknown concepts find nothing.
    assertThat(getJson(api)).isEmpty();
    assertThat(getJson(api + "?concept=quantum%20teleportation")).isEmpty();
  }

  @Test
  @Order(6)
  void jsAndTsConceptRulesFindTheirConcepts() throws Exception {
    List<String> blog =
        candidateBuilder.build(importFixture("next-blog")).stream()
            .map(CandidateBuilder.Candidate::key)
            .toList();
    assertThat(blog)
        .contains(
            "js.modules",
            "js.async",
            "ts.types",
            "react.component",
            "react.state",
            "react.effect",
            "react.custom-hooks",
            "next.app-router",
            "next.route-handlers",
            "next.server-client");
    var todo = candidateBuilder.build(importFixture("express-todo"));
    assertThat(todo)
        .extracting(CandidateBuilder.Candidate::key)
        .contains("express.routing", "express.middleware", "test.unit");
    var routing =
        todo.stream().filter(c -> c.key().equals("express.routing")).findFirst().orElseThrow();
    assertThat(routing.anchors())
        .isNotEmpty()
        .allSatisfy(a -> assertThat(a.ref()).matches("A\\d+"));
    assertThat(routing.anchors().size()).isLessThanOrEqualTo(CandidateBuilder.MAX_ANCHORS);
  }

  private boolean optional(String concept) throws Exception {
    return topicByConcept(concept).path("optional").asBoolean();
  }

  private String difficulty(String concept) throws Exception {
    return topicByConcept(concept).path("difficulty").asString();
  }

  private JsonNode topicByConcept(String concept) throws Exception {
    String id =
        jdbc.sql(
                "SELECT t.id::text FROM topic t WHERE t.path_id = :p AND t.primary_concept_key = :c")
            .param("p", firstPath)
            .param("c", concept)
            .query(String.class)
            .single();
    return getJson("/api/v1/topics/" + id);
  }
}
