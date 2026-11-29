package com.codementor.ai;

/**
 * A schema-valid structured result.
 *
 * @param value converted value
 * @param repaired true if the first answer was invalid and the repair attempt succeeded
 * @param generation underlying generation (model, stats) of the accepted answer
 */
public record StructuredResult<T>(T value, boolean repaired, GenerationResult generation) {}
