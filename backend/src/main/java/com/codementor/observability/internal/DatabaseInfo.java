package com.codementor.observability.internal;

import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Reads PostgreSQL and pgvector versions from the connected database. */
@Component
class DatabaseInfo {

  /** Minimum pgvector version: iterative HNSW scans with filters (DATABASE_DESIGN.md §1). */
  static final String MIN_PGVECTOR = "0.8.0";

  private final JdbcClient jdbc;

  DatabaseInfo(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  Optional<String> pgvectorVersion() {
    return jdbc.sql("SELECT extversion FROM pg_extension WHERE extname = 'vector'")
        .query(String.class)
        .optional();
  }

  String postgresVersion() {
    return jdbc.sql("SHOW server_version").query(String.class).single();
  }

  /**
   * Compares dotted numeric versions ({@code 0.8.7} vs {@code 0.8.0}). Non-numeric suffixes are
   * ignored ({@code 17.12 (Debian ...)} → {@code 17.12}).
   */
  static int compareVersions(String a, String b) {
    String[] pa = numericPart(a).split("\\.");
    String[] pb = numericPart(b).split("\\.");
    for (int i = 0; i < Math.max(pa.length, pb.length); i++) {
      int va = i < pa.length ? Integer.parseInt(pa[i]) : 0;
      int vb = i < pb.length ? Integer.parseInt(pb[i]) : 0;
      if (va != vb) {
        return Integer.compare(va, vb);
      }
    }
    return 0;
  }

  private static String numericPart(String version) {
    String trimmed = version.trim();
    int end = 0;
    while (end < trimmed.length()
        && (Character.isDigit(trimmed.charAt(end)) || trimmed.charAt(end) == '.')) {
      end++;
    }
    String result = trimmed.substring(0, end);
    if (result.isEmpty() || result.startsWith(".") || result.endsWith(".")) {
      throw new IllegalArgumentException("Unparseable version: " + version);
    }
    return result;
  }
}
