package com.codementor.ai.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * Templates path.outline and module.topics render and their schemas validate (PD §5.5, §8; P5-05).
 */
class LearningTemplatesTest {

  final PromptTemplateRegistry registry = new PromptTemplateRegistry();
  final StructuredOutputRunner structured =
      new StructuredOutputRunner(JsonMapper.builder().build());

  Map<String, Object> vars() {
    Map<String, Object> v = new LinkedHashMap<>();
    v.put("level_label", "beginner");
    v.put("language", "English");
    v.put("depth_instruction", "The learner is a beginner.");
    v.put("facts_json", "{\"candidates\":[{\"key\":\"jpa.entity\"}]}");
    v.put("schema_summary", "{\"modules\": [...]}");
    v.put("module_title", "Persistence");
    v.put("concept_keys", "jpa.entity, spring.data.repository");
    v.put("topic_count", 2);
    return v;
  }

  @Test
  void outlineAndTopicsRenderWithTheSystemPromptAndFacts() {
    var outline = registry.render("path.outline", vars());
    assertThat(outline.system())
        .contains("You teach a beginner learner")
        .contains("Answer in English");
    assertThat(outline.user())
        .startsWith("<task>")
        .contains("<facts>{\"candidates\"")
        .contains("Respond with JSON only")
        .contains("{\"modules\": [...]}");
    assertThat(outline.output()).isEqualTo("json:path-outline");
    var topics = registry.render("module.topics", vars());
    assertThat(topics.user())
        .contains("the module \"Persistence\"")
        .contains("explain, identify, trace")
        // v2 (P5-14): exact keys and count, no prerequisite/invented keys, one topic per concept.
        // v3 (P7-11): the title example names no real class (it leaked into other projects).
        .doesNotContain("PetService")
        .contains("a class or file from the anchors")
        .contains("Write exactly 2 topic(s)")
        .contains("in this order: jpa.entity, spring.data.repository")
        .contains("Never write two topics for the same concept");
    assertThat(topics.output()).isEqualTo("json:module-topics");
    Map<String, Object> missing = vars();
    missing.remove("facts_json");
    assertThatThrownBy(() -> registry.render("path.outline", missing))
        .hasMessageContaining("facts_json");
  }

  @Test
  void schemasAcceptValidAnswersAndRejectBrokenOnes() {
    assertThat(
            structured
                .check(
                    "path-outline",
                    "{\"modules\":[{\"title\":\"A\",\"summary\":\"s\",\"concepts\":[\"jpa.entity\"]}]}")
                .valid())
        .isTrue();
    assertThat(structured.check("path-outline", "{\"modules\":[]}").valid()).isFalse();
    assertThat(
            structured
                .check(
                    "path-outline",
                    "{\"modules\":[{\"title\":\"A\",\"summary\":\"s\",\"concepts\":[\"x\"],\"extra\":1}]}")
                .valid())
        .isFalse();
    String topic =
        "{\"concept\":\"jpa.entity\",\"title\":\"T\",\"objectives\":[\"Explain x\",\"Identify y\"],\"difficulty\":\"%s\","
            + "\"estMinutes\":10,\"prerequisites\":[],\"anchors\":[\"A1\"]}";
    assertThat(
            structured
                .check("module-topics", "{\"topics\":[" + topic.formatted("beginner") + "]}")
                .valid())
        .isTrue();
    assertThat(
            structured
                .check("module-topics", "{\"topics\":[" + topic.formatted("expert") + "]}")
                .valid())
        .isFalse();
    String nine = String.join(",", java.util.Collections.nCopies(9, topic.formatted("beginner")));
    assertThat(structured.check("module-topics", "{\"topics\":[" + nine + "]}").valid()).isFalse();
  }
}
