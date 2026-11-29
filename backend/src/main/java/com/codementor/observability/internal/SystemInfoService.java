package com.codementor.observability.internal;

import com.codementor.shared.CodeMentorProperties;
import java.util.List;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.info.BuildProperties;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

/** Assembles the facts shown on the Privacy & data and About pages (PRD FR-140). */
@Service
class SystemInfoService {

  private final CodeMentorProperties properties;
  private final DatabaseInfo database;
  private final ErrorEventStore errors;
  private final ObjectProvider<BuildProperties> build;
  private final Environment environment;

  SystemInfoService(
      CodeMentorProperties properties,
      DatabaseInfo database,
      ErrorEventStore errors,
      ObjectProvider<BuildProperties> build,
      Environment environment) {
    this.properties = properties;
    this.database = database;
    this.errors = errors;
    this.build = build;
    this.environment = environment;
  }

  SystemInfo info() {
    BuildProperties props = build.getIfAvailable();
    return new SystemInfo(
        props == null ? "dev" : props.getVersion(),
        properties.dataDir().toAbsolutePath().toString(),
        redact(environment.getProperty("spring.datasource.url", "")),
        database.postgresVersion(),
        database.pgvectorVersion().orElse(null),
        Runtime.version().toString(),
        false,
        // Outbound destinations are added here as features that use them ship (Ollama: Phase 2,
        // GitHub import: Phase 3). Phase 1 makes no outbound network calls.
        List.of());
  }

  List<ErrorEventView> recentErrors(int limit) {
    return errors.recent(limit).stream()
        .map(r ->
            new ErrorEventView(
                r.id(), r.code(), r.correlationId(), r.source(), r.exceptionClass(), r.createdAt()))
        .toList();
  }

  /** Removes credentials and query parameters from a JDBC URL. */
  static String redact(String jdbcUrl) {
    String withoutQuery = jdbcUrl.split("\\?", 2)[0];
    return withoutQuery.replaceAll("//[^/@]*@", "//");
  }
}
