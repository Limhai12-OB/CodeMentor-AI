package com.codementor.ai.internal;

import com.networknt.schema.Error;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * JSON Schema handling for structured generations (AI_PIPELINE.md §6): loads schemas from {@code
 * classpath:schemas/{name}.schema.json}, extracts JSON from model content (only {@code
 * message.content}, never reasoning), validates, and formats errors for the single repair attempt.
 */
@Component
class StructuredOutputRunner {

  /** Result of parsing + validating one answer. */
  record Check(JsonNode value, List<String> errors) {
    boolean valid() {
      return value != null && errors.isEmpty();
    }
  }

  private static final Pattern THINK_BLOCK = Pattern.compile("(?s)<think>.*?</think>");
  private static final Pattern FENCE = Pattern.compile("(?s)^```[a-zA-Z]*\\s*(.*?)\\s*```$");
  private static final int MAX_CONTENT = 256 * 1024;
  private static final int MAX_ERRORS = 10;

  private final JsonMapper json;
  private final SchemaRegistry registry =
      SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12);
  private final Map<String, JsonNode> schemaNodes = new ConcurrentHashMap<>();
  private final Map<String, Schema> schemas = new ConcurrentHashMap<>();

  StructuredOutputRunner(JsonMapper json) {
    this.json = json;
  }

  /** The schema as JSON, sent in Ollama's {@code format} field. */
  JsonNode schemaNode(String name) {
    return schemaNodes.computeIfAbsent(name, this::loadSchemaNode);
  }

  Check check(String schemaName, String content) {
    if (content == null || content.length() > MAX_CONTENT) {
      return new Check(null, List.of("The answer is empty or too large."));
    }
    String cleaned = THINK_BLOCK.matcher(content).replaceAll("").strip();
    var fence = FENCE.matcher(cleaned);
    if (fence.matches()) {
      cleaned = fence.group(1).strip();
    }
    JsonNode value;
    try {
      value = json.readTree(cleaned);
    } catch (RuntimeException e) {
      return new Check(null, List.of("The answer is not valid JSON."));
    }
    Schema schema =
        schemas.computeIfAbsent(schemaName, n -> registry.getSchema(schemaNode(n).toString()));
    List<String> errors =
        schema.validate(value).stream()
            .limit(MAX_ERRORS)
            .map(StructuredOutputRunner::describe)
            .toList();
    return new Check(value, errors);
  }

  /** Repair instruction listing validation errors (paths + messages only). */
  String repairPrompt(List<String> errors) {
    return "Your previous answer did not match the required JSON schema. Problems:\n- "
        + String.join("\n- ", errors)
        + "\nRespond again with JSON only (no prose, no code fences) that fixes these problems.";
  }

  <T> T convert(JsonNode value, Class<T> type) {
    return json.treeToValue(value, type);
  }

  private static String describe(Error e) {
    String location = e.getInstanceLocation() == null ? "" : e.getInstanceLocation().toString();
    return (location.isEmpty() ? "$" : location) + ": " + e.getMessage();
  }

  private JsonNode loadSchemaNode(String name) {
    if (!name.matches("[a-z0-9-]+")) {
      throw new IllegalArgumentException("Bad schema name " + name);
    }
    try (InputStream in =
        new ClassPathResource("schemas/" + name + ".schema.json").getInputStream()) {
      return json.readTree(new String(in.readAllBytes(), StandardCharsets.UTF_8));
    } catch (IOException e) {
      throw new UncheckedIOException("Missing schema " + name, e);
    }
  }
}
