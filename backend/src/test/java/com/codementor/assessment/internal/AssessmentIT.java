package com.codementor.assessment.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.codementor.support.AbstractFixtureIT;
import com.codementor.support.FakeOllama;
import com.codementor.support.FakeOllama.ChatScript;
import java.net.http.HttpResponse;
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
 * Phase 8 with a stub model (P8-04–P8-11, P8-15; AC-QZ-01–05): generation with validation, blind
 * verification and one targeted regeneration; answers hidden until submission; deterministic and
 * rubric grading; pending answers while the AI is down; disputes; history; topic completion.
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class AssessmentIT extends AbstractFixtureIT {

  static final FakeOllama OLLAMA = new FakeOllama();
  @Autowired JdbcClient jdbc;

  static UUID project;
  static UUID topic; // spring.tx: anchored to PetService#addPet
  static int anchorStart;
  static int anchorEnd;
  static UUID quiz;
  static UUID attempt;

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
    project = importFixture("spring-petshop");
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
    for (JsonNode m : path.path("modules"))
      for (JsonNode t : m.path("topics"))
        if (t.path("title").asString().startsWith("Transactions"))
          topic = UUID.fromString(t.path("id").asString());
    JsonNode anchor = getJson("/api/v1/topics/" + topic).path("anchors").get(0);
    anchorStart = anchor.path("startLine").asInt();
    anchorEnd = anchor.path("endLine").asInt();
  }

  private int masteryEvidence() {
    return jdbc.sql(
            "SELECT evidence_count FROM concept_mastery WHERE project_id = :p AND concept_key = 'spring.tx'")
        .param("p", project)
        .query(Integer.class)
        .single();
  }

  static String q(String json) {
    return json;
  }

  String generated() {
    String excerpt =
        "\"excerpt\": {\"evidence\": \"E1\", \"startLine\": "
            + anchorStart
            + ", \"endLine\": "
            + anchorEnd
            + "}";
    return "{\"questions\": ["
        + "{\"type\": \"CODE_READING\", \"difficulty\": \"intermediate\", \"prompt\": \"What happens to the owner change when pets.save fails?\", "
        + "\"options\": [\"It is rolled back\", \"It is committed\", \"It is retried\", \"It is logged\"], \"correctIndex\": 0, "
        + excerpt
        + ", \"hint\": \"Think about the annotation above the method.\", \"explanation\": \"addPet runs in one transaction [E1].\", \"concepts\": [\"spring.tx\"]},"
        + "{\"type\": \"MCQ\", \"difficulty\": \"beginner\", \"prompt\": \"Which annotation starts a transaction in Spring?\", "
        + "\"options\": [\"@Transactional\", \"@Service\", \"@Autowired\", \"@Bean\"], \"correctIndex\": 0, \"hint\": \"It is on addPet.\", "
        + "\"explanation\": \"See the method [E1].\", \"concepts\": [\"spring.tx\"]},"
        + "{\"type\": \"TRUE_FALSE\", \"difficulty\": \"beginner\", \"prompt\": \"petsOf runs inside a transaction started by addPet.\", "
        + "\"correctBoolean\": false, \"hint\": \"Look at which methods are annotated.\", \"explanation\": \"Only addPet is annotated.\", \"concepts\": [\"spring.tx\"]},"
        + "{\"type\": \"EXPLANATION\", \"difficulty\": \"intermediate\", \"prompt\": \"Explain why the owner update and the pet save succeed or fail together.\", "
        + "\"rubric\": [{\"criterion\": \"Says both changes are in one transaction\", \"weight\": 3, \"critical\": true}, {\"criterion\": \"Mentions rollback on failure\", \"weight\": 2, \"critical\": false}], "
        + "\"modelAnswer\": \"addPet is transactional, so both changes commit together or roll back together when an exception occurs.\", "
        + "\"hint\": \"What does the annotation guarantee?\", \"explanation\": \"One transaction covers both [E1].\", \"concepts\": [\"spring.tx\"]},"
        + "{\"type\": \"DEBUGGING\", \"difficulty\": \"intermediate\", \"prompt\": \"After the change shown, what happens if pets.save fails?\", "
        + "\"options\": [\"The owner change stays saved\", \"Both changes roll back\", \"The method won't compile\", \"Spring retries the save\"], \"correctIndex\": 0, "
        + excerpt
        + ", \"hint\": \"Which line is different?\", \"explanation\": \"Without the annotation there is no transaction [E1].\", \"concepts\": [\"spring.tx\"]},"
        + "{\"type\": \"MCQ\", \"difficulty\": \"beginner\", \"prompt\": \"Which of these is NOT an annotation?\", "
        + "\"options\": [\"a\", \"b\", \"c\", \"d\"], \"correctIndex\": 0, \"hint\": \"h\", \"explanation\": \"x\", \"concepts\": []}"
        + "]}";
  }

  static final String SHORT =
      "{\"questions\": [{\"type\": \"SHORT_ANSWER\", \"difficulty\": \"beginner\", \"prompt\": \"Name the annotation that makes addPet transactional.\", "
          + "\"accepted\": [\"@Transactional\", \"Transactional\"], \"modelAnswer\": \"@Transactional\", "
          + "\"rubric\": [{\"criterion\": \"Names @Transactional\", \"weight\": 2, \"critical\": true}, {\"criterion\": \"Spelled as an annotation\", \"weight\": 1, \"critical\": false}], "
          + "\"hint\": \"It is the line above the method signature.\", \"explanation\": \"Line [E1].\", \"concepts\": [\"spring.tx\"]}]}";

  @Test
  @Order(1)
  void aQuizIsGeneratedValidatedAndVerified_AC_QZ_01_02() throws Exception {
    int before = OLLAMA.requests("/api/chat").size();
    OLLAMA.enqueueChat(
        ChatScript.ok(null, generated()),
        // The verifier agrees on q1–q4 and disagrees on the true/false key: that question is
        // dropped.
        ChatScript.ok(
            null,
            "{\"answers\": [{\"questionId\": \"q1\", \"choice\": 0, \"confidence\": \"high\", \"issue\": null},"
                + "{\"questionId\": \"q2\", \"choice\": 0, \"confidence\": \"high\", \"issue\": null},"
                + "{\"questionId\": \"q3\", \"choice\": 1, \"confidence\": \"medium\", \"issue\": null},"
                + "{\"questionId\": \"q4\", \"choice\": null, \"confidence\": \"high\", \"issue\": null},"
                + "{\"questionId\": \"q5\", \"choice\": 0, \"confidence\": \"high\", \"issue\": null}]}"),
        ChatScript.ok(null, SHORT),
        ChatScript.ok(
            null,
            "{\"answers\": [{\"questionId\": \"q1\", \"choice\": null, \"confidence\": \"high\", \"issue\": null}]}"));
    HttpResponse<String> r =
        send("POST", "/api/v1/topics/" + topic + "/quizzes", "{\"questionCount\": 5}", Map.of());
    assertThat(r.statusCode()).as(r.body()).isEqualTo(202);
    quiz = UUID.fromString(json.readTree(r.body()).path("quizId").asString());
    awaitJob(json.readTree(r.body()).path("job").path("id").asString(), "SUCCEEDED");

    List<JsonNode> calls =
        OLLAMA.requests("/api/chat").subList(before, OLLAMA.requests("/api/chat").size());
    assertThat(calls).hasSize(4);
    // Blind verification: the verifier sees the questions but never the keys.
    String verify = calls.get(1).toString();
    assertThat(verify)
        .contains("You check quiz questions")
        .doesNotContain("correctIndex")
        .doesNotContain("correctBoolean");

    HttpResponse<String> view = get("/api/v1/quizzes/" + quiz);
    assertThat(view.statusCode()).as(view.body()).isEqualTo(200);
    // AC-QZ-03: nothing that gives the answer away before submission.
    assertThat(view.body())
        .doesNotContain(
            "correctIndex", "rubric", "modelAnswer", "accepted", "explanation", "one transaction");
    JsonNode v = json.readTree(view.body());
    assertThat(v.path("status").asString()).isEqualTo("READY");
    assertThat(v.path("questions")).hasSize(5);
    assertThat(v.path("questions").findValuesAsString("type"))
        .containsExactly("CODE_READING", "MCQ", "EXPLANATION", "DEBUGGING", "SHORT_ANSWER");
    JsonNode code = v.path("questions").get(0).path("excerpt");
    assertThat(code.path("path").asString()).endsWith("PetService.java");
    assertThat(code.path("code").asString())
        .contains("public Pet addPet(Long ownerId, Pet pet)")
        .contains("@Transactional");
    // The debugging question shows the deterministic modification (the annotation removed).
    JsonNode debugging = v.path("questions").get(3).path("excerpt");
    assertThat(debugging.path("modified").path("operator").asString())
        .isEqualTo("REMOVE_ANNOTATION");
    assertThat(debugging.path("modified").path("before").asString()).isEqualTo("@Transactional");
    assertThat(debugging.path("code").asString()).doesNotContain("@Transactional");
    assertThat(v.path("questions").get(1).path("answerFormat").asString()).isEqualTo("CHOICE");
    assertThat(v.path("questions").get(2).path("answerFormat").asString()).isEqualTo("TEXT");
    assertThat(v.path("questions").get(0).path("hasHint").asBoolean()).isTrue();
    // "It is on addPet." doesn't contain the key; it's kept.
    assertThat(v.path("questions").get(1).path("hasHint").asBoolean()).isTrue();

    assertThat(getJson("/api/v1/topics/" + topic).path("practice").path("quizzes").asInt())
        .isEqualTo(1);
    JsonNode list = getJson("/api/v1/topics/" + topic + "/quizzes");
    assertThat(list).hasSize(1);
    assertThat(list.get(0).path("questionCount").asInt()).isEqualTo(5);
  }

  String questionId(int i) throws Exception {
    return getJson("/api/v1/quizzes/" + quiz).path("questions").get(i).path("id").asString();
  }

  @Test
  @Order(2)
  void anAttemptIsAnsweredAndGraded_AC_QZ_03_04() throws Exception {
    HttpResponse<String> s = send("POST", "/api/v1/quizzes/" + quiz + "/attempts", "", Map.of());
    assertThat(s.statusCode()).as(s.body()).isEqualTo(201);
    attempt = UUID.fromString(json.readTree(s.body()).path("id").asString());
    HttpResponse<String> again =
        send("POST", "/api/v1/quizzes/" + quiz + "/attempts", "", Map.of());
    assertThat(again.statusCode()).isEqualTo(200);
    assertThat(json.readTree(again.body()).path("id").asString()).isEqualTo(attempt.toString());

    String base = "/api/v1/attempts/" + attempt;
    // Wrong format → 400; answers are upserted.
    assertThat(
            send("PUT", base + "/answers/" + questionId(0), "{\"text\": \"x\"}", Map.of())
                .statusCode())
        .isEqualTo(400);
    assertThat(
            send("PUT", base + "/answers/" + questionId(0), "{\"selectedIndex\": 2}", Map.of())
                .statusCode())
        .isEqualTo(200);
    assertThat(
            send("PUT", base + "/answers/" + questionId(0), "{\"selectedIndex\": 0}", Map.of())
                .statusCode())
        .isEqualTo(200);
    HttpResponse<String> hint =
        send("POST", base + "/questions/" + questionId(1) + "/hint", "", Map.of());
    assertThat(json.readTree(hint.body()).path("hint").asString()).isEqualTo("It is on addPet.");
    // Before submission nothing is revealed.
    assertThat(get(base).body()).doesNotContain("correctIndex", "modelAnswer");

    OLLAMA.enqueueChat(
        ChatScript.ok(
            null,
            "{\"criteria\": [{\"id\": \"c1\", \"judgement\": \"MET\", \"reason\": \"Says it is one transaction.\", \"quote\": \"one transaction\"},"
                + "{\"id\": \"c2\", \"judgement\": \"MET\", \"reason\": \"Mentions rolling back.\", \"quote\": \"not in the answer\"}],"
                + "\"feedback\": {\"didWell\": \"You named the transaction.\", \"improve\": \"Nothing major.\", \"keyIdea\": \"All or nothing.\", \"evidence\": [\"E1\", \"E9\"]},"
                + "\"misconception\": null}"));
    String explanation =
        "Because addPet is one transaction, both changes are rolled back together if the save throws.";
    HttpResponse<String> submit =
        send(
            "POST",
            base + "/submit",
            "{\"answers\": [{\"questionId\": \""
                + questionId(1)
                + "\", \"selectedIndex\": 0},"
                + "{\"questionId\": \""
                + questionId(2)
                + "\", \"text\": "
                + jsonString(explanation)
                + "},"
                + "{\"questionId\": \""
                + questionId(3)
                + "\", \"selectedIndex\": 1},"
                + "{\"questionId\": \""
                + questionId(4)
                + "\", \"text\": \"`@transactional`\"}]}",
            Map.of());
    assertThat(submit.statusCode()).as(submit.body()).isEqualTo(202);
    JsonNode submitted = json.readTree(submit.body());
    assertThat(submitted.path("status").asString()).isEqualTo("GRADING");
    awaitJob(submitted.path("gradingJob").path("id").asString(), "SUCCEEDED");

    String grading = OLLAMA.requests("/api/chat").getLast().toString();
    assertThat(grading)
        .contains("<learner_answer>" + explanation + "</learner_answer>")
        .contains("Do not output a score");

    JsonNode result = getJson(base);
    assertThat(result.path("status").asString()).isEqualTo("GRADED");
    // MCQ 1 + MCQ 1 + explanation 1 + debugging 0 + short answer 1 = 4 / 5
    assertThat(result.path("score").decimalValue()).isEqualByComparingTo("0.8");
    assertThat(result.path("objective").path("correct").asInt()).isEqualTo(2);
    assertThat(result.path("objective").path("total").asInt()).isEqualTo(3);
    assertThat(result.path("aiEvaluated").asInt()).isEqualTo(1);
    assertThat(result.path("topicCompleted").asBoolean()).isTrue();
    JsonNode r0 = result.path("results").get(0);
    assertThat(r0.path("grader").asString()).isEqualTo("DETERMINISTIC");
    assertThat(r0.path("expected").path("correctIndex").asInt()).isZero();
    assertThat(r0.path("explanation").asString()).contains("{{cite:").doesNotContain("[E1]");
    assertThat(r0.path("evidence").get(0).path("path").asString()).endsWith("PetService.java");
    assertThat(result.path("results").get(1).path("hintUsed").asBoolean()).isTrue();
    JsonNode written = result.path("results").get(2);
    assertThat(written.path("grader").asString()).isNotEqualTo("DETERMINISTIC");
    assertThat(written.path("score").decimalValue()).isEqualByComparingTo("1");
    assertThat(written.path("confidence").asString()).isEqualTo("HIGH");
    assertThat(written.path("criteria").get(0).path("criterion").asString())
        .isEqualTo("Says both changes are in one transaction");
    assertThat(written.path("feedback").path("keyIdea").asString()).isEqualTo("All or nothing.");
    assertThat(written.path("expected").path("modelAnswer").asString())
        .startsWith("addPet is transactional");
    assertThat(result.path("results").get(3).path("correct").asBoolean()).isFalse();
    JsonNode shortAnswer = result.path("results").get(4);
    assertThat(shortAnswer.path("grader").asString()).isEqualTo("DETERMINISTIC");
    assertThat(shortAnswer.path("score").decimalValue()).isEqualByComparingTo("1");

    assertThat(getJson("/api/v1/topics/" + topic).path("status").asString()).isEqualTo("COMPLETED");
    HttpResponse<String> late =
        send("PUT", base + "/answers/" + questionId(0), "{\"selectedIndex\": 1}", Map.of());
    assertThat(late.statusCode()).isEqualTo(409);
    assertThat(json.readTree(late.body()).path("code").asString())
        .isEqualTo("ATTEMPT_ALREADY_SUBMITTED");
  }

  @Test
  @Order(3)
  void disputesAndHistory_AC_QZ_05() throws Exception {
    String base = "/api/v1/attempts/" + attempt + "/answers/" + questionId(2) + "/dispute";
    // P9-03: grading produced a mastery estimate for the topic's concept.
    int counted = masteryEvidence();
    assertThat(counted).isPositive();
    HttpResponse<String> d =
        send("POST", base, "{\"reason\": \"I think my answer was fine.\"}", Map.of());
    assertThat(d.statusCode()).as(d.body()).isEqualTo(200);
    assertThat(json.readTree(d.body()).path("disputed").asBoolean()).isTrue();
    assertThat(json.readTree(d.body()).path("disputeReason").asString())
        .isEqualTo("I think my answer was fine.");
    // AC-QZ-06: a disputed answer no longer counts towards mastery...
    assertThat(masteryEvidence()).isEqualTo(counted - 1);
    HttpResponse<String> u = send("DELETE", base, "", Map.of());
    assertThat(json.readTree(u.body()).path("disputed").asBoolean()).isFalse();
    // ...and counts again once the dispute is withdrawn.
    assertThat(masteryEvidence()).isEqualTo(counted);

    JsonNode page = getJson("/api/v1/projects/" + project + "/attempts");
    assertThat(page.path("totalItems").asInt()).isEqualTo(1);
    JsonNode item = page.path("items").get(0);
    assertThat(item.path("topicTitle").asString()).startsWith("Transactions");
    assertThat(item.path("aiEvaluated").asInt()).isEqualTo(1);
    assertThat(item.path("pending").asInt()).isZero();
    assertThat(getJson("/api/v1/quizzes/" + quiz + "/attempts")).hasSize(1);

    // P9-02: the path, the attempt, the hint, the auto-completion and both dispute changes are in
    // the learning history, in one study session; no learner text is copied into it.
    List<String> types =
        jdbc.sql("SELECT type FROM learning_event WHERE project_id = :p ORDER BY created_at, id")
            .param("p", project)
            .query(String.class)
            .list();
    assertThat(types)
        .contains("PATH_GENERATED", "HINT_USED", "QUIZ_ATTEMPTED", "TOPIC_STATUS_CHANGED")
        .filteredOn("ANSWER_DISPUTED"::equals)
        .hasSize(2);
    assertThat(types).filteredOn("HINT_USED"::equals).hasSize(1);
    assertThat(
            jdbc.sql(
                    "SELECT payload->>'to' FROM learning_event WHERE project_id = :p AND type = 'TOPIC_STATUS_CHANGED' AND topic_id = :t")
                .param("p", project)
                .param("t", topic)
                .query(String.class)
                .list())
        .contains("COMPLETED");
    assertThat(
            jdbc.sql(
                    "SELECT count(*) FROM learning_event WHERE project_id = :p AND payload::text LIKE '%answer was fine%'")
                .param("p", project)
                .query(Long.class)
                .single())
        .isZero();
    assertThat(
            jdbc.sql(
                    "SELECT count(*) FROM learning_session WHERE project_id = :p AND ended_at IS NULL")
                .param("p", project)
                .query(Long.class)
                .single())
        .isEqualTo(1);
  }

  @Test
  @Order(4)
  void writtenAnswersWaitWhileTheAiIsDown_FR_100() throws Exception {
    HttpResponse<String> s = send("POST", "/api/v1/quizzes/" + quiz + "/attempts", "", Map.of());
    assertThat(s.statusCode()).isEqualTo(201);
    String base = "/api/v1/attempts/" + json.readTree(s.body()).path("id").asString();
    send("PUT", base + "/answers/" + questionId(0), "{\"selectedIndex\": 0}", Map.of());
    send(
        "PUT",
        base + "/answers/" + questionId(2),
        "{\"text\": \"Both writes share a transaction and roll back together.\"}",
        Map.of());
    OLLAMA.setDown(true);
    try {
      HttpResponse<String> submit = send("POST", base + "/submit", "", Map.of());
      assertThat(submit.statusCode()).isEqualTo(202);
      awaitJob(json.readTree(submit.body()).path("gradingJob").path("id").asString(), "FAILED");
      JsonNode r = getJson(base);
      assertThat(r.path("status").asString()).isEqualTo("PARTIALLY_PENDING");
      assertThat(r.path("score").isNull()).isTrue();
      assertThat(r.path("results").get(0).path("status").asString()).isEqualTo("GRADED");
      assertThat(r.path("results").get(2).path("status").asString()).isEqualTo("PENDING");
      assertThat(r.path("results").get(2).path("pendingReason").asString())
          .isEqualTo("AI_UNAVAILABLE");
      // Unanswered objective questions score 0; the empty written answer skips the model.
      assertThat(r.path("results").get(4).path("score").decimalValue()).isEqualByComparingTo("0");
    } finally {
      OLLAMA.setDown(false);
    }
    OLLAMA.enqueueChat(
        ChatScript.ok(
            null,
            "{\"criteria\": [{\"id\": \"c1\", \"judgement\": \"MET\", \"reason\": \"r\"}, {\"id\": \"c2\", \"judgement\": \"PARTIAL\", \"reason\": \"r\"}],"
                + "\"feedback\": {\"didWell\": \"a\", \"improve\": \"b\", \"keyIdea\": \"c\"}, \"misconception\": null}"),
        // raw = (3 + 1) / 5 = 0.8 is borderline → a second opinion, which disagrees.
        ChatScript.ok(
            null,
            "{\"criteria\": [{\"id\": \"c1\", \"judgement\": \"PARTIAL\", \"reason\": \"r\"}, {\"id\": \"c2\", \"judgement\": \"PARTIAL\", \"reason\": \"r\"}],"
                + "\"feedback\": {\"didWell\": \"a\", \"improve\": \"b\", \"keyIdea\": \"c\"}, \"misconception\": \"Thinks rollback is automatic for every exception.\"}"));
    HttpResponse<String> e = send("POST", base + "/evaluate", "{\"scope\": \"PENDING\"}", Map.of());
    assertThat(e.statusCode()).as(e.body()).isEqualTo(202);
    awaitJob(json.readTree(e.body()).path("job").path("id").asString(), "SUCCEEDED");
    JsonNode r = getJson(base);
    assertThat(r.path("status").asString()).isEqualTo("GRADED");
    JsonNode written = r.path("results").get(2);
    // Disagreement keeps the lower score (0.5) with LOW confidence.
    assertThat(written.path("score").decimalValue()).isEqualByComparingTo("0.5");
    assertThat(written.path("confidence").asString()).isEqualTo("LOW");
    assertThat(written.path("misconception").asString()).startsWith("Thinks rollback");
    List<JsonNode> calls = OLLAMA.requests("/api/chat");
    assertThat(calls.getLast().path("options").path("seed").asInt())
        .isEqualTo(RubricGrader.SECOND_OPINION_SEED);
  }

  @Test
  @Order(5)
  void aQuizWithTooFewValidQuestionsFails_AC_QZ_02() throws Exception {
    String bad =
        "{\"questions\": [{\"type\": \"MCQ\", \"difficulty\": \"beginner\", \"prompt\": \"Which is NOT used?\", \"options\": [\"a\", \"b\", \"c\", \"d\"], \"correctIndex\": 0, \"hint\": \"h\", \"explanation\": \"x\", \"concepts\": []}]}";
    OLLAMA.enqueueChat(ChatScript.ok(null, bad), ChatScript.ok(null, bad));
    HttpResponse<String> r =
        send("POST", "/api/v1/topics/" + topic + "/quizzes", "{\"questionCount\": 3}", Map.of());
    assertThat(r.statusCode()).isEqualTo(202);
    UUID failed = UUID.fromString(json.readTree(r.body()).path("quizId").asString());
    JsonNode job = awaitJob(json.readTree(r.body()).path("job").path("id").asString(), "FAILED");
    assertThat(job.toString()).contains("INVALID_OUTPUT");
    HttpResponse<String> view = get("/api/v1/quizzes/" + failed);
    assertThat(view.statusCode()).isEqualTo(409);
    assertThat(json.readTree(view.body()).path("code").asString()).isEqualTo("QUIZ_NOT_READY");
    assertThat(
            send(
                    "POST",
                    "/api/v1/topics/" + topic + "/quizzes",
                    "{\"questionCount\": 11}",
                    Map.of())
                .statusCode())
        .isEqualTo(400);
  }

  // ------------------------------------------------------------------ progress (P9-05)

  @Test
  @Order(6)
  void progressSummaryMasteryHistorySessionsAndRecommendations_P9_05() throws Exception {
    // Expected counts come from the active path (it also holds foundational topics).
    List<String> statuses = new java.util.ArrayList<>();
    String firstOpen = null;
    for (JsonNode m :
        getJson("/api/v1/projects/" + project + "/learning-paths/active").path("modules"))
      for (JsonNode t : m.path("topics"))
        if (!t.path("optional").asBoolean()) {
          statuses.add(t.path("status").asString());
          if (firstOpen == null && t.path("status").asString().equals("NOT_STARTED"))
            firstOpen = t.path("title").asString();
        }
    int completed = (int) statuses.stream().filter("COMPLETED"::equals).count();
    JsonNode summary = getJson("/api/v1/projects/" + project + "/progress");
    assertThat(summary.path("overall").path("total").asInt()).isEqualTo(statuses.size());
    assertThat(summary.path("overall").path("completed").asInt()).isEqualTo(completed);
    assertThat(completed).isPositive(); // the passed quiz completed its topic
    assertThat(summary.path("overall").path("percent").asInt())
        .isEqualTo(Math.round(100f * completed / statuses.size()));
    int moduleTotal = 0;
    for (JsonNode m : summary.path("modules")) moduleTotal += m.path("total").asInt();
    assertThat(moduleTotal).isEqualTo(statuses.size());
    assertThat(summary.path("quizzesTaken").asInt()).isGreaterThanOrEqualTo(2);
    assertThat(summary.path("lastActivityAt").isNull()).isFalse();

    // Bands with their evidence; the estimate is rounded to one decimal (UX §6).
    JsonNode mastery = getJson("/api/v1/projects/" + project + "/progress/mastery");
    JsonNode tx = null;
    for (JsonNode c : mastery.path("concepts"))
      if (c.path("key").asString().equals("spring.tx")) tx = c;
    assertThat(tx).isNotNull();
    assertThat(tx.path("label").asString()).isNotBlank();
    assertThat(tx.path("band").asString())
        .isIn("NOT_ENOUGH_DATA", "NEEDS_REVIEW", "DEVELOPING", "STRONG");
    assertThat(tx.path("evidenceCount").asInt()).isPositive();
    assertThat(tx.path("aiEvaluatedCount").asInt()).isPositive();
    assertThat(tx.path("topicIds").toString()).contains(topic.toString());
    double estimate = tx.path("estimate").asDouble();
    assertThat(Math.round(estimate * 10) / 10.0).isEqualTo(estimate);
    assertThat(mastery.path("thresholds").path("strong").asDouble()).isEqualTo(0.8);
    assertThat(mastery.path("disclaimer").asString()).contains("AI-evaluated answers can be wrong");

    // History: readable titles, newest first, cursor pagination and a type filter.
    JsonNode first = getJson("/api/v1/projects/" + project + "/progress/history?limit=2");
    assertThat(first.path("items")).hasSize(2);
    String cursor = first.path("nextCursor").asString();
    assertThat(cursor).isNotBlank();
    JsonNode second =
        getJson("/api/v1/projects/" + project + "/progress/history?limit=2&cursor=" + cursor);
    assertThat(second.path("items").get(0).path("createdAt").asString())
        .isLessThanOrEqualTo(first.path("items").get(1).path("createdAt").asString());
    assertThat(second.path("items").get(0).path("id").asString())
        .isNotEqualTo(first.path("items").get(1).path("id").asString());
    JsonNode hints = getJson("/api/v1/projects/" + project + "/progress/history?type=HINT_USED");
    assertThat(hints.path("items")).hasSize(1);
    assertThat(hints.path("items").get(0).path("title").asString())
        .isEqualTo("Used a hint in a quiz on “Transactions in PetService”");
    JsonNode paths =
        getJson("/api/v1/projects/" + project + "/progress/history?type=PATH_GENERATED");
    assertThat(paths.path("items").get(0).path("title").asString())
        .startsWith("Generated a learning path");
    assertThat(
            send("GET", "/api/v1/projects/" + project + "/progress/history?type=NOPE", "", Map.of())
                .statusCode())
        .isEqualTo(400);

    JsonNode sessions = getJson("/api/v1/projects/" + project + "/progress/sessions");
    assertThat(sessions.path("items")).isNotEmpty();
    assertThat(sessions.path("items").get(0).path("eventCount").asInt()).isPositive();

    // The completed topic isn't stale yet; the first open topic is next in the path.
    JsonNode recs = getJson("/api/v1/projects/" + project + "/recommendations");
    assertThat(recs.size()).isBetween(1, 3);
    JsonNode next = null;
    for (JsonNode r : recs) if (r.path("kind").asString().equals("NEXT_TOPIC")) next = r;
    assertThat(next).as(recs.toString()).isNotNull();
    assertThat(next.path("title").asString()).isEqualTo(firstOpen);
    assertThat(next.path("reasons").toString()).contains("NEXT_IN_PATH");
    assertThat(next.path("reasonText").asString())
        .isEqualTo("Continue with “" + firstOpen + "”: it's next in your path.");
    assertThat(next.path("coachNote").isNull()).isTrue(); // off by default

    // P9-09: with coach notes on, the first recommendation gets one sentence from the facts.
    setCoachNotes(true);
    try {
      int before = OLLAMA.requests("/api/chat").size();
      OLLAMA.enqueueChat(
          ChatScript.ok(
              null,
              "{\"note\": \"Start with "
                  + firstOpen
                  + " next; it builds on what you finished.\"}"));
      JsonNode withNote = getJson("/api/v1/projects/" + project + "/recommendations");
      assertThat(withNote.get(0).path("coachNote").asString())
          .isEqualTo("Start with " + firstOpen + " next; it builds on what you finished.");
      String prompt = OLLAMA.requests("/api/chat").get(before).toString();
      assertThat(prompt).contains("study tip").contains(firstOpen);
      // Same recommendations: served from the cache, no second model call.
      getJson("/api/v1/projects/" + project + "/recommendations");
      assertThat(OLLAMA.requests("/api/chat")).hasSize(before + 1);
      // The dashboard never generates notes.
      for (JsonNode r : getJson("/api/v1/dashboard").path("recommendations"))
        assertThat(r.path("recommendation").path("coachNote").isNull()).isTrue();
    } finally {
      setCoachNotes(false);
    }
  }

  private void setCoachNotes(boolean on) throws Exception {
    var runtime = (tools.jackson.databind.node.ObjectNode) getJson("/api/v1/ai/runtime");
    runtime.remove("version");
    runtime.put("coachNotesEnabled", on);
    HttpResponse<String> r = send("PUT", "/api/v1/ai/runtime", runtime.toString(), Map.of());
    assertThat(r.statusCode()).as(r.body()).isEqualTo(200);
  }

  @Test
  @Order(7)
  void theDashboardBringsProjectsTogether_P9_06() throws Exception {
    JsonNode d = getJson("/api/v1/dashboard");
    // Our project had the latest learning activity, so it leads the dashboard.
    JsonNode activity = d.path("recentActivity");
    assertThat(activity.size()).isBetween(1, 8);
    assertThat(activity.get(0).path("projectId").asString()).isEqualTo(project.toString());
    assertThat(activity.get(0).path("entry").path("title").asString()).isNotBlank();
    JsonNode cont = d.path("continueLearning");
    assertThat(cont.path("projectId").asString()).isEqualTo(project.toString());
    assertThat(cont.path("reason").asString()).isIn("IN_PROGRESS", "NEXT_TOPIC");
    assertThat(cont.path("topicTitle").asString()).isNotBlank();
    JsonNode row = null;
    for (JsonNode p : d.path("progress"))
      if (p.path("projectId").asString().equals(project.toString())) row = p;
    assertThat(row).isNotNull();
    assertThat(row.path("completed").asInt()).isPositive();
    assertThat(row.path("total").asInt()).isGreaterThanOrEqualTo(row.path("completed").asInt());
    assertThat(d.path("recommendations").size()).isBetween(1, 3);
    for (JsonNode r : d.path("recommendations")) {
      assertThat(r.path("projectName").asString()).isNotBlank();
      assertThat(r.path("recommendation").path("reasonText").asString()).isNotBlank();
    }
  }

  @Test
  @Order(8)
  void aWeakAreasQuizCoversTheWeakConceptsAcrossTopics_FR_099() throws Exception {
    // Make spring.tx weak: this learner's graded answers on it become wrong.
    jdbc.sql(
            """
            UPDATE quiz_answer a SET score = 0 FROM quiz_attempt t, quiz q
            WHERE a.attempt_id = t.id AND t.quiz_id = q.id AND q.project_id = :p AND a.status = 'GRADED'
            """)
        .param("p", project)
        .update();
    JsonNode tx = null;
    for (JsonNode c : getJson("/api/v1/projects/" + project + "/progress/mastery").path("concepts"))
      if (c.path("key").asString().equals("spring.tx")) tx = c;
    assertThat(tx.path("band").asString()).isEqualTo("NEEDS_REVIEW");

    int before = OLLAMA.requests("/api/chat").size();
    // New wording: the same questions as the topic quiz would be dropped as repeats.
    String reworded =
        generated()
            .replace(
                "What happens to the owner change when pets.save fails?",
                "If saving the pet throws, what state is the owner record left in afterwards?")
            .replace(
                "Which annotation starts a transaction in Spring?",
                "Name the Spring marker placed on addPet that opens a database transaction.")
            .replace(
                "petsOf runs inside a transaction started by addPet.",
                "The read method petsOf declares its own transactional boundary.")
            .replace(
                "Explain why the owner update and the pet save succeed or fail together.",
                "Describe how both database writes in addPet are kept consistent with each other.")
            .replace(
                "After the change shown, what happens if pets.save fails?",
                "With the annotation removed as shown, which outcome follows a failed save?");
    OLLAMA.enqueueChat(
        ChatScript.ok(null, reworded),
        ChatScript.ok(
            null,
            "{\"answers\": [{\"questionId\": \"q1\", \"choice\": 0, \"confidence\": \"high\", \"issue\": null},"
                + "{\"questionId\": \"q2\", \"choice\": 0, \"confidence\": \"high\", \"issue\": null},"
                + "{\"questionId\": \"q3\", \"choice\": 0, \"confidence\": \"high\", \"issue\": null},"
                + "{\"questionId\": \"q4\", \"choice\": null, \"confidence\": \"high\", \"issue\": null},"
                + "{\"questionId\": \"q5\", \"choice\": 0, \"confidence\": \"high\", \"issue\": null}]}"));
    HttpResponse<String> r =
        send(
            "POST",
            "/api/v1/projects/" + project + "/quizzes/weak-areas",
            "{\"questionCount\": 5}",
            Map.of());
    assertThat(r.statusCode()).as(r.body()).isEqualTo(202);
    UUID weak = UUID.fromString(json.readTree(r.body()).path("quizId").asString());
    awaitJob(json.readTree(r.body()).path("job").path("id").asString(), "SUCCEEDED");

    JsonNode view = getJson("/api/v1/quizzes/" + weak);
    assertThat(view.path("kind").asString()).isEqualTo("WEAK_AREAS");
    assertThat(view.path("topicId").isNull()).isTrue();
    assertThat(view.path("questions").size()).isGreaterThanOrEqualTo(3);
    // The prompt was about the weak concepts, built from the covering topic's code.
    String prompt = OLLAMA.requests("/api/chat").get(before).toString();
    assertThat(prompt).contains("your weak areas:").contains("<evidence id=\\\"E1\\\"");
    assertThat(
            jdbc.sql(
                    "SELECT DISTINCT c.concept_key FROM quiz_question_concept c JOIN quiz_question q ON q.id = c.question_id WHERE q.quiz_id = :q")
                .param("q", weak)
                .query(String.class)
                .list())
        .containsExactly("spring.tx");
  }

  @Test
  @Order(9)
  void progressHistoryAndAttemptsSurviveARestart_AC_PR_03_AC_AI_03() throws Exception {
    List<String> paths =
        List.of(
            "/api/v1/projects/" + project + "/progress",
            "/api/v1/projects/" + project + "/progress/mastery",
            "/api/v1/projects/" + project + "/progress/history?limit=200",
            "/api/v1/projects/" + project + "/progress/sessions?limit=100",
            "/api/v1/projects/" + project + "/attempts",
            "/api/v1/topics/" + topic,
            // AC-AI-03: model assignments persist too.
            "/api/v1/ai/routing");
    Map<String, JsonNode> before = new java.util.LinkedHashMap<>();
    for (String p : paths) before.put(p, withoutVolatile(getJson(p)));

    // A second application instance starts from nothing but the database and data directory.
    // Command-line arguments outrank application.yml (default properties would lose to the
    // configured local database), and the instance must be on the test database before any use.
    String dbUrl = environment.getProperty("spring.datasource.url");
    assertThat(dbUrl).doesNotContain("localhost:5432");
    try (var restarted =
        new org.springframework.boot.builder.SpringApplicationBuilder(
                com.codementor.CodeMentorApplication.class)
            .run(
                "--server.port=0",
                "--spring.datasource.url=" + dbUrl,
                "--spring.datasource.username="
                    + environment.getProperty("spring.datasource.username"),
                "--spring.datasource.password="
                    + environment.getProperty("spring.datasource.password"),
                "--codementor.data-dir=" + environment.getProperty("codementor.data-dir"),
                "--codementor.ai.default-ollama-url=" + OLLAMA.url())) {
      assertThat(restarted.getEnvironment().getProperty("spring.datasource.url")).isEqualTo(dbUrl);
      String port = restarted.getEnvironment().getProperty("local.server.port");
      for (String p : paths) {
        HttpResponse<String> r =
            http.send(
                java.net.http.HttpRequest.newBuilder(
                        java.net.URI.create("http://127.0.0.1:" + port + p))
                    .GET()
                    .build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(r.statusCode()).as(p + " " + r.body()).isEqualTo(200);
        assertThat(withoutVolatile(json.readTree(r.body()))).as(p).isEqualTo(before.get(p));
      }
    }
  }

  /**
   * Mastery estimates decay with time, so their exact values may differ by a hair between reads.
   */
  private JsonNode withoutVolatile(JsonNode node) {
    JsonNode copy = node.deepCopy();
    for (JsonNode c : copy.path("concepts"))
      if (c instanceof tools.jackson.databind.node.ObjectNode o) o.remove("estimate");
    return copy;
  }

  @Test
  @Order(99)
  void resetClearsProgressButKeepsThePathAndProject_AC_PR_04() throws Exception {
    String name = getJson("/api/v1/projects/" + project).path("name").asString();
    HttpResponse<String> wrong =
        send(
            "POST",
            "/api/v1/projects/" + project + "/progress/reset",
            "{\"confirmName\": \"not the name\"}",
            Map.of());
    assertThat(wrong.statusCode()).isEqualTo(409);
    assertThat(json.readTree(wrong.body()).path("code").asString())
        .isEqualTo("CONFIRMATION_REQUIRED");
    assertThat(getJson("/api/v1/projects/" + project + "/progress").path("quizzesTaken").asInt())
        .isPositive(); // nothing was deleted

    HttpResponse<String> ok =
        send(
            "POST",
            "/api/v1/projects/" + project + "/progress/reset",
            "{\"confirmName\": " + jsonString(name) + "}",
            Map.of());
    assertThat(ok.statusCode()).as(ok.body()).isEqualTo(204);

    JsonNode summary = getJson("/api/v1/projects/" + project + "/progress");
    assertThat(summary.path("overall").path("completed").asInt()).isZero();
    assertThat(summary.path("overall").path("total").asInt()).isPositive(); // path remains
    assertThat(summary.path("quizzesTaken").asInt()).isZero();
    assertThat(summary.path("lastActivityAt").isNull()).isTrue();
    assertThat(getJson("/api/v1/topics/" + topic).path("status").asString())
        .isEqualTo("NOT_STARTED");
    for (JsonNode c : getJson("/api/v1/projects/" + project + "/progress/mastery").path("concepts"))
      assertThat(c.path("evidenceCount").asInt()).isZero();
    assertThat(getJson("/api/v1/projects/" + project + "/progress/history").path("items"))
        .isEmpty();
    assertThat(getJson("/api/v1/projects/" + project + "/attempts").path("totalItems").asInt())
        .isZero();
    for (String table : List.of("concept_mastery", "learning_session"))
      assertThat(
              jdbc.sql("SELECT count(*) FROM " + table + " WHERE project_id = :p")
                  .param("p", project)
                  .query(Long.class)
                  .single())
          .as(table)
          .isZero();
    // Without graded answers there are no weak areas to practise (FR-099).
    HttpResponse<String> none =
        send("POST", "/api/v1/projects/" + project + "/quizzes/weak-areas", "{}", Map.of());
    assertThat(none.statusCode()).isEqualTo(409);
    assertThat(json.readTree(none.body()).path("code").asString())
        .isEqualTo("NOT_ENOUGH_MASTERY_DATA");
    // Quizzes and the project stay.
    assertThat(getJson("/api/v1/quizzes/" + quiz).path("status").asString()).isEqualTo("READY");
    assertThat(getJson("/api/v1/projects/" + project).path("id").asString())
        .isEqualTo(project.toString());
  }
}
