package com.codementor.explanation.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Section validation (P6-05): headings found leniently; the list matches each template's front
 * matter.
 */
class ExplanationSectionsTest {

  @Test
  void requiredSectionsMirrorTheTemplatesFrontMatter() throws Exception {
    for (Map.Entry<String, List<String>> e : ExplanationService.REQUIRED_SECTIONS.entrySet()) {
      String text = Files.readString(Path.of("src/main/resources/prompts", e.getKey(), "v1.md"));
      String line =
          text.lines().filter(l -> l.startsWith("required_sections:")).findFirst().orElseThrow();
      List<String> declared =
          Arrays.stream(line.substring(line.indexOf('[') + 1, line.indexOf(']')).split(","))
              .map(String::strip)
              .toList();
      assertThat(declared).as(e.getKey()).isEqualTo(e.getValue());
    }
  }

  @Test
  void headingsAreRecognisedAtAnyLevelWithOptionalColon() {
    assertThat(ExplanationService.hasSection("## Purpose\ntext", "Purpose")).isTrue();
    assertThat(ExplanationService.hasSection("### how it works:\n1.", "How it works")).isTrue();
    assertThat(ExplanationService.hasSection("The purpose is…", "Purpose")).isFalse();
    assertThat(ExplanationService.hasSection("## Purposeful\n", "Purpose")).isFalse();
  }
}
