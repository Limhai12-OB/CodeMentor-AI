package com.codementor.ai;

import java.util.Objects;

/**
 * Expected JSON output of a structured generation.
 *
 * @param schemaName schema file under {@code resources/schemas/}, without {@code .schema.json}
 * @param type record type the validated JSON is converted to
 */
public record StructuredOutput<T>(String schemaName, Class<T> type) {
  public StructuredOutput {
    Objects.requireNonNull(schemaName);
    Objects.requireNonNull(type);
  }
}
