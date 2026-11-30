package com.codementor.ai.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.codementor.grounding.TokenBudget;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;

/**
 * Phase 6 templates (PROMPT_DESIGN §5.1–5.4, §8; P6-04): render with the system prompt, keep the
 * untrusted parts delimited, stay within budget at maximum inputs, and match reviewed snapshots
 * ({@code src/test/resources/prompt-snapshots}; update with {@code -Dgolden.update=true}).
 */
class ExplanationTemplatesTest {

  static final Path SNAPSHOTS = Path.of("src/test/resources/prompt-snapshots");
  static final List<String> MARKDOWN =
      List.of(
          "explanation.symbol",
          "explanation.range",
          "explanation.file",
          "explanation.concept",
          "chat.answer",
          "overview.narrative",
          "concept.quick");

  final PromptTemplateRegistry registry = new PromptTemplateRegistry();
  final StructuredOutputRunner structured =
      new StructuredOutputRunner(JsonMapper.builder().build());

  static Map<String, Object> vars(String facts, String evidence) {
    Map<String, Object> v = new LinkedHashMap<>();
    v.put("level_label", "beginner");
    v.put("language", "English");
    v.put("target_label", "PetService.save(Pet)");
    v.put("start", 31);
    v.put("end", 40);
    v.put("depth_instruction", "Define every technical term the first time you use it.");
    v.put("length_target", "250–500 words");
    v.put("limited", true);
    v.put("facts_json", facts);
    v.put("evidence_blocks", evidence);
    v.put("question", "Where are pets saved?");
    v.put("recent_symbols", "[\"PetService\"]");
    v.put("prev_turns", "What does PetController do?");
    v.put("message", "and where are they saved?");
    v.put("schema_summary", "{\"query\": string, \"symbols\": string[]}");
    return v;
  }

  static final String EVIDENCE =
      "<evidence id=\"E1\" path=\"src/PetService.java\" lines=\"31-40\" kind=\"METHOD\">\n31 | public Pet save(Pet p) {\n</evidence>";

  @ParameterizedTest
  @ValueSource(
      strings = {
        "explanation.symbol",
        "explanation.range",
        "explanation.file",
        "explanation.concept",
        "chat.answer",
        "overview.narrative",
        "concept.quick"
      })
  void markdownTemplatesCarryTheRulesTheFactsAndTheCitationReminder(String id) {
    var p = registry.render(id, vars("{\"symbol\":\"PetService.save\"}", EVIDENCE));
    assertThat(p.system()).contains("Never invent files").contains("Answer in English");
    assertThat(p.user())
        .startsWith("<task>")
        .contains("<facts>{\"symbol\":\"PetService.save\"}</facts>")
        .contains("<evidence id=\"E1\"")
        .endsWith(
            "Reminder: follow <task>. Cite as [E#] or [E#:start-end]. Use only the evidence and facts above.");
  }

  @Test
  void sectionsAndVariantsFollowTheSpec() {
    var v = vars("{}", EVIDENCE);
    assertThat(registry.render("explanation.symbol", v).user())
        .contains("## Purpose\n")
        .contains("## How it works\n")
        .contains("## Concepts\n")
        .contains("## Watch out for\n")
        .contains("Do not write a \"Related code\" section");
    assertThat(registry.render("explanation.file", v).user())
        .contains("## Structure\n")
        .doesNotContain("## How it works");
    assertThat(registry.render("explanation.range", v).user())
        .contains("selected lines 31–40")
        .contains("briefly say what surrounds it");
    assertThat(registry.render("explanation.concept", v).user()).contains("## Why this design");
    assertThat(registry.render("overview.narrative", v).user())
        .contains("At most 250 words")
        .contains("Mention only technologies listed in <facts>");
    // The learner's question is delimited; the limited-evidence note appears only when flagged.
    assertThat(registry.render("chat.answer", v).user())
        .contains("<learner_input>Where are pets saved?</learner_input>")
        .contains("(evidence for this question looks weak)");
    v.put("limited", false);
    assertThat(registry.render("chat.answer", v).user()).doesNotContain("looks weak");
  }

  @Test
  void rewriteQueryIsJsonWithASchema() {
    var p = registry.render("chat.rewrite_query", vars("{}", ""));
    assertThat(p.output()).isEqualTo("json:chat-rewrite");
    assertThat(p.user())
        .contains(
            "<learner_input>\nPrevious: What does PetController do?\nLatest: and where are they saved?\n</learner_input>");
    assertThat(
            structured
                .check(
                    "chat-rewrite",
                    "{\"query\":\"where pets are saved\",\"symbols\":[\"PetService\"]}")
                .valid())
        .isTrue();
    assertThat(
            structured
                .check(
                    "chat-rewrite",
                    "{\"query\":\"q\",\"symbols\":[\"a\",\"b\",\"c\",\"d\",\"e\",\"f\"]}")
                .valid())
        .isFalse();
  }

  @Test
  void templateOverheadStaysSmallAtMaximumInputs() {
    // Inputs are budgeted by the context assembler; the templates themselves must stay small so the
    // budget isn't eaten by instructions (RAG §8; checklist "renders within budget").
    String facts = "{\"x\":\"" + "y".repeat(4000) + "\"}";
    String evidence = EVIDENCE.repeat(20);
    for (String id : MARKDOWN) {
      var p = registry.render(id, vars(facts, evidence));
      int inputs =
          TokenBudget.code(facts)
              + TokenBudget.code(evidence)
              + TokenBudget.prose("Where are pets saved?");
      int overhead = TokenBudget.prose(p.system()) + TokenBudget.prose(p.user()) - inputs;
      assertThat(overhead).as(id).isLessThan(700);
    }
  }

  @Test
  void renderedTemplatesMatchReviewedSnapshots() throws Exception {
    boolean update = Boolean.getBoolean("golden.update");
    for (String id :
        List.of(
            "explanation.symbol",
            "explanation.range",
            "explanation.file",
            "explanation.concept",
            "chat.answer",
            "chat.rewrite_query",
            "overview.narrative",
            "concept.quick")) {
      var p = registry.render(id, vars("{\"symbol\":\"PetService.save\"}", EVIDENCE));
      String rendered =
          "# "
              + id
              + " v"
              + p.version()
              + "\n## system\n"
              + p.system()
              + "\n## user\n"
              + p.user()
              + "\n";
      Path file = SNAPSHOTS.resolve(id + ".txt");
      if (update || !Files.exists(file)) {
        Files.createDirectories(SNAPSHOTS);
        Files.writeString(file, rendered, StandardCharsets.UTF_8);
      }
      assertThat(rendered)
          .as("prompt snapshot drift for " + id + ": review, then run with -Dgolden.update=true")
          .isEqualTo(Files.readString(file, StandardCharsets.UTF_8));
    }
  }

  @Test
  void theLessonTemplateRendersTheExcerptPlaceholderLiterally() {
    var v = vars("{\"topic\":\"Transactions\"}", EVIDENCE);
    v.put("topic_title", "Transactions in PetService");
    v.put("objectives", "Explain transactions; Identify @Transactional");
    v.put("excerpt_syntax", "{{excerpt:E#:start-end}}");
    var p = registry.render("lesson.generate", v);
    assertThat(p.user())
        .contains("teaches \"Transactions in PetService\"")
        .contains("{{excerpt:E#:start-end}}")
        .contains("## How this project implements it")
        .contains("Q: <question>")
        .endsWith("Use excerpt placeholders for code.");
    assertThat(p.system()).contains("Never invent files");
    var addon =
        registry.render(
            "lesson.addon",
            Map.of(
                "topic_title",
                "T",
                "missing",
                "analogy",
                "lesson_excerpt",
                "x",
                "schema_summary",
                "{}"));
    assertThat(addon.output()).isEqualTo("json:lesson-addon");
    assertThat(
            structured
                .check(
                    "lesson-addon",
                    "{\"analogy\":\"Like a bank.\",\"commonMistakes\":[],\"knowledgeChecks\":[{\"question\":\"Why is it here?\",\"answer\":\"Because.\"}]}")
                .valid())
        .isTrue();
    assertThat(structured.check("lesson-addon", "{\"analogy\":1}").valid()).isFalse();
  }
}
