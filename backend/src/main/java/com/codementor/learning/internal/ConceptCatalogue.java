package com.codementor.learning.internal;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

/** The versioned concept catalogue ({@code concepts/catalogue.yaml}, LESSON_GENERATION.md §2). */
@Component
class ConceptCatalogue {

  /** Fact patterns; empty lists mean "not used". Any non-empty matcher may match. */
  record Match(
      List<String> role,
      List<String> annotation,
      List<String> relation,
      List<String> hook,
      List<String> kind,
      List<String> modifier,
      List<String> signature,
      List<String> routeFramework,
      List<String> fileRole,
      List<String> declaredType,
      List<String> language) {}

  record Concept(
      String key,
      String label,
      String difficulty,
      String technology,
      List<String> prerequisites,
      Match match,
      List<String> anchorKinds) {}

  record Foundational(
      String key,
      String label,
      String difficulty,
      String technology,
      @Nullable String whenLanguage,
      List<String> whenAnyConcept) {}

  private final String version;
  private final List<Concept> concepts = new ArrayList<>();
  private final List<Foundational> foundational = new ArrayList<>();

  ConceptCatalogue() throws IOException {
    this(new ClassPathResource("concepts/catalogue.yaml").getInputStream());
  }

  @SuppressWarnings("unchecked")
  ConceptCatalogue(InputStream in) throws IOException {
    try (in) {
      Map<String, Object> doc = new Yaml(new SafeConstructor(new LoaderOptions())).load(in);
      version = (String) doc.get("version");
      for (Map<String, Object> c : (List<Map<String, Object>>) doc.get("concepts")) {
        Map<String, Object> m = (Map<String, Object>) c.getOrDefault("match", Map.of());
        concepts.add(
            new Concept(
                (String) c.get("key"),
                (String) c.get("label"),
                (String) c.get("difficulty"),
                (String) c.get("technology"),
                list(c.get("prerequisites")),
                new Match(
                    list(m.get("role")),
                    list(m.get("annotation")),
                    list(m.get("relation")),
                    list(m.get("hook")),
                    list(m.get("kind")),
                    list(m.get("modifier")),
                    list(m.get("signature")),
                    list(m.get("routeFramework")),
                    list(m.get("fileRole")),
                    list(m.get("declaredType")),
                    list(m.get("language"))),
                list(c.get("anchorKinds"))));
      }
      for (Map<String, Object> f :
          (List<Map<String, Object>>) doc.getOrDefault("foundational", List.of())) {
        foundational.add(
            new Foundational(
                (String) f.get("key"),
                (String) f.get("label"),
                (String) f.get("difficulty"),
                (String) f.get("technology"),
                (String) f.get("whenLanguage"),
                list(f.get("whenAnyConcept"))));
      }
    }
  }

  @SuppressWarnings("unchecked")
  private static List<String> list(@Nullable Object o) {
    return o == null ? List.of() : ((List<Object>) o).stream().map(String::valueOf).toList();
  }

  String version() {
    return version;
  }

  List<Concept> concepts() {
    return concepts;
  }

  List<Foundational> foundational() {
    return foundational;
  }
}
