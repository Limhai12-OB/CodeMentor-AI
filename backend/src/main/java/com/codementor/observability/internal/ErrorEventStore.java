package com.codementor.observability.internal;

import com.codementor.shared.Ids;
import com.codementor.shared.UnhandledErrorOccurred;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Keeps the most recent unexpected errors in {@code error_event} for local troubleshooting
 * (SYSTEM_ARCHITECTURE.md §7.5). Stores metadata only and retains at most {@value #RETAINED} rows.
 */
@Component
class ErrorEventStore {

  static final int RETAINED = 500;

  private final JdbcClient jdbc;

  ErrorEventStore(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @EventListener
  void on(UnhandledErrorOccurred event) {
    jdbc.sql(
            """
            INSERT INTO error_event (id, code, correlation_id, source, exception_class, created_at)
            VALUES (:id, :code, :correlationId, :source, :exceptionClass, now())
            """)
        .param("id", Ids.newId())
        .param("code", event.code())
        .param("correlationId", event.correlationId() == null ? "none" : event.correlationId())
        .param("source", truncate(event.source(), 300))
        .param("exceptionClass", truncate(event.exceptionClass(), 300))
        .update();
    jdbc.sql(
            """
            DELETE FROM error_event WHERE id IN (
              SELECT id FROM error_event ORDER BY created_at DESC OFFSET :retained)
            """)
        .param("retained", RETAINED)
        .update();
  }

  List<ErrorEventRow> recent(int limit) {
    return jdbc.sql(
            """
            SELECT id, code, correlation_id, source, exception_class, created_at
            FROM error_event ORDER BY created_at DESC LIMIT :limit
            """)
        .param("limit", limit)
        .query((rs, n) ->
            new ErrorEventRow(
                rs.getObject("id", UUID.class),
                rs.getString("code"),
                rs.getString("correlation_id"),
                rs.getString("source"),
                rs.getString("exception_class"),
                rs.getTimestamp("created_at").toInstant()))
        .list();
  }

  private static String truncate(String value, int max) {
    if (value == null) {
      return null;
    }
    return value.length() <= max ? value : value.substring(0, max);
  }

  record ErrorEventRow(
      UUID id,
      String code,
      String correlationId,
      String source,
      String exceptionClass,
      Instant createdAt) {}
}
