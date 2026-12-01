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
}
