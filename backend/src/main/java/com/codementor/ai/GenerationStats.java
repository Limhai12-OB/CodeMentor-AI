package com.codementor.ai;

/**
 * Timing and token counts. Durations in milliseconds; Ollama reports nanoseconds, converted here.
 *
 * @param loadMs time Ollama spent loading the model ({@code load_duration})
 * @param firstTokenMs wall-clock time to the first streamed token (thinking or content)
 * @param firstContentMs wall-clock time to the first content token
 * @param totalMs wall-clock total
 * @param inputTokens {@code prompt_eval_count}
 * @param outputTokens {@code eval_count} (includes thinking tokens)
 * @param tokensPerSecond {@code eval_count / eval_duration}
 */
public record GenerationStats(
    Long loadMs,
    Long firstTokenMs,
    Long firstContentMs,
    long totalMs,
    Integer inputTokens,
    Integer outputTokens,
    Double tokensPerSecond) {}
