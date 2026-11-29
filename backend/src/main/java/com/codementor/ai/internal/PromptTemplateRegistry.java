package com.codementor.ai.internal;

import com.samskivert.mustache.Mustache;
import com.samskivert.mustache.MustacheException;
import com.samskivert.mustache.Template;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;

/**
 * Versioned prompt templates from {@code classpath:prompts/{id}/v{n}.md} (PROMPT_DESIGN.md §5, §9).
 * Front matter declares id, version, task, variables, the system template, and the output kind.
 * Rendering is logic-less (JMustache) and fails on missing variables. Values are inserted without
 * HTML escaping; untrusted text is escaped by the caller when building evidence blocks.
 */
@Component
class PromptTemplateRegistry {

  /** A parsed template version. */
  record PromptTemplate(
      String id,
      int version,
      String task,
      List<String> variables,
      String system,
      String output,
      Template body) {}

  /** Rendered messages ready for the chat API. */
  record RenderedPrompt(
      String templateId, int version, String system, String user, String output) {}

  private static final Pattern FRONT_MATTER =
      Pattern.compile("\\A---\\R(.*?)\\R---\\R(.*)\\z", Pattern.DOTALL);
  private static final Pattern FILE = Pattern.compile(".*/prompts/([a-z0-9._-]+)/v(\\d+)\\.md$");

  private final Mustache.Compiler compiler =
      Mustache.compiler().escapeHTML(false).strictSections(true);
  private final Map<String, List<PromptTemplate>> templates = new HashMap<>();

  @Autowired
  PromptTemplateRegistry() {
    this("classpath*:prompts/*/v*.md");
  }

  PromptTemplateRegistry(String pattern) {
    try {
      for (Resource r : new PathMatchingResourcePatternResolver().getResources(pattern)) {
        PromptTemplate t = parse(r);
        templates.computeIfAbsent(t.id(), k -> new ArrayList<>()).add(t);
      }
    } catch (IOException e) {
      throw new UncheckedIOException("Can't load prompt templates", e);
    }
    templates.values().forEach(l -> l.sort(Comparator.comparingInt(PromptTemplate::version)));
  }

  /** Latest version of a template. */
  PromptTemplate latest(String id) {
    List<PromptTemplate> versions = templates.get(id);
    if (versions == null || versions.isEmpty()) {
      throw new IllegalArgumentException("Unknown prompt template " + id);
    }
    return versions.getLast();
  }

  Optional<PromptTemplate> find(String id, int version) {
    return templates.getOrDefault(id, List.of()).stream()
        .filter(t -> t.version() == version)
        .findFirst();
  }

  /** Renders a template (and its system template) with variables; missing variables fail. */
  RenderedPrompt render(String id, Map<String, Object> variables) {
    PromptTemplate t = latest(id);
    for (String required : t.variables()) {
      if (!variables.containsKey(required)) {
        throw new IllegalArgumentException(
            "Template " + id + " requires variable '" + required + "'");
      }
    }
    String system = null;
    if (t.system() != null && !t.system().equals("none")) {
      system = latest(t.system()).body().execute(variables).strip();
    }
    try {
      return new RenderedPrompt(
          t.id(), t.version(), system, t.body().execute(variables).strip(), t.output());
    } catch (MustacheException e) {
      throw new IllegalArgumentException(
          "Template " + id + " failed to render: " + e.getMessage(), e);
    }
  }

  private PromptTemplate parse(Resource resource) throws IOException {
    String path = resource.getURL().toString();
    Matcher file = FILE.matcher(path);
    if (!file.matches()) {
      throw new IllegalStateException("Bad prompt template path " + path);
    }
    String text = resource.getContentAsString(StandardCharsets.UTF_8);
    Matcher m = FRONT_MATTER.matcher(text);
    if (!m.matches()) {
      throw new IllegalStateException("Prompt template " + path + " has no front matter");
    }
    Map<String, String> meta = new LinkedHashMap<>();
    for (String line : m.group(1).split("\\R")) {
      int colon = line.indexOf(':');
      if (colon > 0) {
        meta.put(line.substring(0, colon).trim(), line.substring(colon + 1).trim());
      }
    }
    String id = meta.get("id");
    int version = Integer.parseInt(meta.getOrDefault("version", "0"));
    if (!file.group(1).equals(id) || Integer.parseInt(file.group(2)) != version) {
      throw new IllegalStateException("Front matter id/version don't match the file path: " + path);
    }
    List<String> variables =
        Arrays.stream(
                meta.getOrDefault("variables", "").replace("[", "").replace("]", "").split(","))
            .map(String::trim)
            .filter(v -> !v.isEmpty())
            .toList();
    return new PromptTemplate(
        id,
        version,
        meta.get("task"),
        variables,
        meta.getOrDefault("system", "none"),
        meta.getOrDefault("output", "markdown"),
        compiler.compile(m.group(2)));
  }
}
