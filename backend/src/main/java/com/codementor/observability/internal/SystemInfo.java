package com.codementor.observability.internal;

import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * Response of {@code GET /api/v1/system/info} (API_CONTRACTS.md §11.2).
 *
 * @param version application version
 * @param dataDir absolute path of the local data directory
 * @param databaseUrlRedacted JDBC URL without credentials or parameters
 * @param postgresVersion PostgreSQL server version
 * @param pgvectorVersion installed pgvector extension version
 * @param javaVersion runtime Java version
 * @param telemetry always {@code false}: no data leaves the machine
 * @param networkDestinations outbound destinations the app can contact, and when
 */
record SystemInfo(
    String version,
    String dataDir,
    String databaseUrlRedacted,
    String postgresVersion,
    @Nullable String pgvectorVersion,
    String javaVersion,
    boolean telemetry,
    List<NetworkDestination> networkDestinations) {

  /** {@code local}: the destination is this computer (loopback or the Docker host). */
  record NetworkDestination(String host, String purpose, String when, boolean local) {}
}
