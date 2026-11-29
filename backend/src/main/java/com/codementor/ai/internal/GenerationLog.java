package com.codementor.ai.internal;

import com.codementor.shared.Ids;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Writes metadata-only generation records (never prompt or response text; SYSTEM_ARCHITECTURE
 * §7.3).
 */
@Component
class GenerationLog {

  enum Outcome {
    OK,
    CANCELLED,
    TIMEOUT,
    INVALID_OUTPUT,
    REPAIRED,
    MODEL_UNAVAILABLE,
    ERROR
  }

  record Entry(
      UUID projectId,
      String task,
      String model,
      String template,
      Integer templateVersion,
      Integer inputTokens,
      Integer outputTokens,
      Integer thinkingTokens,
      Long loadMs,
      Long firstTokenMs,
      Long firstContentMs,
      Long totalMs,
      Outcome outcome,
      int schemaErrors,
      boolean repairAttempted,
      boolean fallbackUsed) {}

  private final JdbcClient jdbc;

  GenerationLog(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  void record(Entry e) {
    jdbc.sql(
            """
            INSERT INTO ai_generation_log (id, project_id, task_type, model, prompt_template, prompt_version,
              input_tokens, output_tokens, thinking_tokens, load_ms, first_token_ms, first_content_ms, total_ms,
              outcome, schema_errors_count, repair_attempted, fallback_used)
            VALUES (:id, :project, :task, :model, :template, :version, :input, :output, :thinking, :load, :first,
              :firstContent, :total, :outcome, :schemaErrors, :repair, :fallback)
            """)
        .param("id", Ids.newId())
        .param("project", e.projectId())
        .param("task", e.task())
        .param("model", e.model())
        .param("template", e.template())
        .param("version", e.templateVersion())
        .param("input", e.inputTokens())
        .param("output", e.outputTokens())
        .param("thinking", e.thinkingTokens())
        .param("load", toInt(e.loadMs()))
        .param("first", toInt(e.firstTokenMs()))
        .param("firstContent", toInt(e.firstContentMs()))
        .param("total", toInt(e.totalMs()))
        .param("outcome", e.outcome().name())
        .param("schemaErrors", e.schemaErrors())
        .param("repair", e.repairAttempted())
        .param("fallback", e.fallbackUsed())
        .update();
  }

  private static Integer toInt(Long v) {
    return v == null ? null : (int) Math.min(Integer.MAX_VALUE, v);
  }
}
