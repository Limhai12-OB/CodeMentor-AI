package com.codementor.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.codementor.support.AbstractIntegrationTest;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.json.JsonMapper;

/** P1-05, P1-07: local-exposure protections and the error model (SECURITY_ARCHITECTURE.md §8). */
class SecurityIT extends AbstractIntegrationTest {

  @Autowired JsonMapper json;

  @Test
  void rejectsForeignHostHeaderToDefeatDnsRebinding() throws Exception {
    HttpResponse<String> r = get("/api/v1/system/info", Map.of("Host", "evil.example.com:8080"));
    assertThat(r.statusCode()).isEqualTo(403);
    assertThat(r.headers().firstValue("Content-Type"))
        .hasValueSatisfying(ct -> assertThat(ct).startsWith("application/problem+json"));
    assertThat(problem(r).get("code")).isEqualTo("HOST_NOT_ALLOWED");
  }

  @Test
  void acceptsLocalHostNames() throws Exception {
    assertThat(get("/api/v1/system/info", Map.of("Host", "localhost:8080")).statusCode())
        .isEqualTo(200);
    assertThat(get("/api/v1/system/info", Map.of("Host", "127.0.0.1")).statusCode()).isEqualTo(200);
  }

  @Test
  void mutatingRequestWithoutClientHeaderIsRejected() throws Exception {
    HttpResponse<String> r = post("/api/v1/jobs/" + UUID.randomUUID() + "/cancel", Map.of());
    assertThat(r.statusCode()).isEqualTo(403);
    assertThat(problem(r).get("code")).isEqualTo("CSRF_HEADER_MISSING");
  }

  @Test
  void mutatingRequestFromForeignOriginIsRejected() throws Exception {
    HttpResponse<String> r =
        post(
            "/api/v1/jobs/" + UUID.randomUUID() + "/cancel",
            Map.of("X-CodeMentor-Client", "web", "Origin", "https://evil.example.com"));
    assertThat(r.statusCode()).isEqualTo(403);
    assertThat(problem(r).get("code")).isIn("ORIGIN_NOT_ALLOWED");
  }

  @Test
  void mutatingRequestWithHeaderReachesTheController() throws Exception {
    HttpResponse<String> r =
        post(
            "/api/v1/jobs/" + UUID.randomUUID() + "/cancel",
            Map.of("X-CodeMentor-Client", "web", "Origin", "http://localhost:3000"));
    assertThat(r.statusCode()).isEqualTo(404);
    assertThat(problem(r).get("code")).isEqualTo("JOB_NOT_FOUND");
  }

  @Test
  void corsPreflightAllowsOnlyTheFrontendOrigin() throws Exception {
    HttpResponse<String> allowed = preflight("http://localhost:3000");
    assertThat(allowed.headers().firstValue("Access-Control-Allow-Origin"))
        .contains("http://localhost:3000");
    HttpResponse<String> denied = preflight("https://evil.example.com");
    assertThat(denied.headers().firstValue("Access-Control-Allow-Origin")).isEmpty();
  }

  @Test
  void securityHeadersArePresent() throws Exception {
    HttpResponse<String> r = get("/api/v1/system/info");
    assertThat(r.headers().firstValue("X-Content-Type-Options")).contains("nosniff");
    assertThat(r.headers().firstValue("X-Frame-Options")).contains("DENY");
    assertThat(r.headers().firstValue("Referrer-Policy")).contains("no-referrer");
  }

  @Test
  void correlationIdIsEchoedOrGenerated() throws Exception {
    HttpResponse<String> echoed =
        get("/api/v1/system/info", Map.of("X-Correlation-Id", "test-correlation-1"));
    assertThat(echoed.headers().firstValue("X-Correlation-Id")).contains("test-correlation-1");
    HttpResponse<String> generated = get("/api/v1/system/info");
    assertThat(generated.headers().firstValue("X-Correlation-Id")).isPresent();
  }

  @Test
  void unknownRouteIsAProblemWithStableCodeAndNoStackTrace() throws Exception {
    HttpResponse<String> r = get("/api/v1/does-not-exist", Map.of("X-Correlation-Id", "cid-404"));
    assertThat(r.statusCode()).isEqualTo(404);
    Map<?, ?> problem = problem(r);
    assertThat(problem.get("code")).isEqualTo("RESOURCE_NOT_FOUND");
    assertThat(problem.get("correlationId")).isEqualTo("cid-404");
    assertThat(problem.get("type"))
        .isEqualTo("https://codementor.local/problems/resource-not-found");
    assertThat(r.body()).doesNotContain("Exception").doesNotContain("at com.");
  }

  @Test
  void invalidPathParameterIsAValidationProblem() throws Exception {
    HttpResponse<String> r = get("/api/v1/jobs/not-a-uuid");
    assertThat(r.statusCode()).isEqualTo(400);
    assertThat(problem(r).get("code")).isEqualTo("VALIDATION_FAILED");
  }

  private HttpResponse<String> preflight(String origin) throws Exception {
    HttpRequest request =
        HttpRequest.newBuilder(url("/api/v1/jobs/" + UUID.randomUUID() + "/cancel"))
            .method("OPTIONS", HttpRequest.BodyPublishers.noBody())
            .header("Origin", origin)
            .header("Access-Control-Request-Method", "POST")
            .header("Access-Control-Request-Headers", "x-codementor-client")
            .build();
    return http.send(request, HttpResponse.BodyHandlers.ofString());
  }

  private Map<?, ?> problem(HttpResponse<String> r) {
    return json.readValue(r.body(), Map.class);
  }
}
