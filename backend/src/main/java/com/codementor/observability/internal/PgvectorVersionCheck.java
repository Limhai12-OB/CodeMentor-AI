package com.codementor.observability.internal;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * Fails startup when the {@code vector} extension is missing or older than {@value
 * DatabaseInfo#MIN_PGVECTOR}, so a misconfigured database is detected immediately instead of
 * surfacing as wrong search results later.
 */
@Component
class PgvectorVersionCheck implements ApplicationRunner {

  private static final Logger log = LoggerFactory.getLogger(PgvectorVersionCheck.class);

  private final DatabaseInfo database;

  PgvectorVersionCheck(DatabaseInfo database) {
    this.database = database;
  }

  @Override
  public void run(ApplicationArguments args) {
    String version =
        database
            .pgvectorVersion()
            .orElseThrow(() ->
                new IllegalStateException(
                    "The pgvector extension is not installed in the database. "
                        + "Use the pgvector/pgvector image from docker-compose.yml."));
    if (DatabaseInfo.compareVersions(version, DatabaseInfo.MIN_PGVECTOR) < 0) {
      throw new IllegalStateException(
          "pgvector "
              + version
              + " is too old; CodeMentor requires >= "
              + DatabaseInfo.MIN_PGVECTOR
              + ".");
    }
    log.info("Database ready: PostgreSQL {}, pgvector {}", database.postgresVersion(), version);
  }
}
