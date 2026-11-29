package com.codementor;

import static org.assertj.core.api.Assertions.assertThat;

import com.codementor.support.AbstractIntegrationTest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.json.JsonMapper;

/** P1-08, P1-11: health, system info, migrations and pgvector. */
class PlatformIT extends AbstractIntegrationTest {

  @Autowired JdbcClient jdbc;
  @Autowired JsonMapper json;

  @Test
  void migrationsCreatePlatformTablesAndSeedLocalUser() {
    List<String> tables =
        jdbc.sql("SELECT table_name FROM information_schema.tables WHERE table_schema = 'public'")
            .query(String.class)
            .list();
    assertThat(tables).contains("app_user", "idempotency_key", "error_event", "job", "job_event");
    assertThat(jdbc.sql("SELECT count(*) FROM app_user").query(Long.class).single()).isEqualTo(1L);
  }

  @Test
  void pgvectorIsInstalledAndRecentEnough() {
    String version =
        jdbc.sql("SELECT extversion FROM pg_extension WHERE extname = 'vector'")
            .query(String.class)
            .single();
    assertThat(version).startsWith("0.8.");
    // vector type usable
    assertThat(
            jdbc.sql("SELECT '[1,2,3]'::vector <=> '[1,2,3]'::vector").query(Double.class).single())
        .isZero();
  }

  @Test
  void healthReportsUpWithDatabase() throws Exception {
    HttpResponse<String> response = get("/actuator/health");
    assertThat(response.statusCode()).isEqualTo(200);
    Map<?, ?> body = json.readValue(response.body(), Map.class);
    assertThat(body.get("status")).isEqualTo("UP");
    assertThat(((Map<?, ?>) body.get("components")).containsKey("db")).isTrue();
  }

  @Test
  void onlyListedActuatorEndpointsAreExposed() throws Exception {
    assertThat(get("/actuator/info").statusCode()).isEqualTo(200);
    assertThat(get("/actuator/env").statusCode()).isEqualTo(404);
    assertThat(get("/actuator/beans").statusCode()).isEqualTo(404);
  }

  @Test
  void systemInfoReportsRealFactsAndNoTelemetry() throws Exception {
    HttpResponse<String> response = get("/api/v1/system/info");
    assertThat(response.statusCode()).isEqualTo(200);
    Map<?, ?> body = json.readValue(response.body(), Map.class);
    assertThat(body.get("telemetry")).isEqualTo(false);
    assertThat((String) body.get("pgvectorVersion")).startsWith("0.8.");
    assertThat((String) body.get("postgresVersion")).startsWith("17");
    assertThat((String) body.get("databaseUrlRedacted"))
        .doesNotContain("password")
        .doesNotContain("?");
    assertThat((String) body.get("dataDir")).isNotBlank();
    // FR-140: outbound destinations are the configured Ollama address and GitHub (import only).
    List<?> destinations = (List<?>) body.get("networkDestinations");
    assertThat(destinations).hasSize(2);
    assertThat(destinations.stream().map(d -> ((Map<?, ?>) d).get("purpose").toString()))
        .anyMatch(p -> p.contains("Ollama"))
        .anyMatch(p -> p.contains("GitHub"));
  }

  @Test
  void systemErrorsValidatesLimit() throws Exception {
    assertThat(get("/api/v1/system/errors?limit=5").statusCode()).isEqualTo(200);
    HttpResponse<String> bad = get("/api/v1/system/errors?limit=0");
    assertThat(bad.statusCode()).isEqualTo(400);
    assertThat(json.readValue(bad.body(), Map.class).get("code")).isEqualTo("VALIDATION_FAILED");
  }
}
