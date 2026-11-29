package com.codementor.support;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * Base class for integration tests: the real application on a random port against PostgreSQL +
 * pgvector in Docker, using the same pinned image as docker-compose.yml (TESTING_STRATEGY.md §6).
 */
// Never reach a real local Ollama from tests: classes that need AI start a FakeOllama and register
// its URL (a @DynamicPropertySource overrides these). Background embedding gives up immediately
// instead of retrying for 5 min. FakeOllama's bag-of-words vectors have lower cosine values than a
// real model, hence the lower similarity floor.
@org.springframework.test.context.TestPropertySource(
    properties = {
      "codementor.ai.default-ollama-url=http://127.0.0.1:9",
      "codementor.indexing.ai-retry-max-wait=0s",
      "codementor.indexing.semantic-min-similarity=0.05"
    })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
public abstract class AbstractIntegrationTest {

  /** pgvector/pgvector:pg17 pinned by digest; must match docker-compose.yml. */
  public static final String PGVECTOR_IMAGE =
      "pgvector/pgvector@sha256:b513c48566e4777cd3370451400000c78eda6a08131d68f4c31d4a76f27bd8fd";

  /**
   * Singleton container shared by all test classes (Spring caches application contexts across
   * classes, so the database must outlive each class). Testcontainers' Ryuk removes it at JVM exit.
   */
  static final PostgreSQLContainer POSTGRES =
      new PostgreSQLContainer(
          DockerImageName.parse(PGVECTOR_IMAGE).asCompatibleSubstituteFor("postgres"));

  private static final Path DATA_DIR;

  static {
    // Lets tests send arbitrary Host headers (DNS-rebinding protection tests).
    System.setProperty("jdk.httpclient.allowRestrictedHeaders", "host");
    POSTGRES.start();
    try {
      DATA_DIR = Files.createTempDirectory("codementor-it-");
    } catch (IOException e) {
      throw new IllegalStateException(e);
    }
  }

  @DynamicPropertySource
  static void properties(DynamicPropertyRegistry registry) {
    registry.add("codementor.data-dir", DATA_DIR::toString);
    registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
    registry.add("spring.datasource.username", POSTGRES::getUsername);
    registry.add("spring.datasource.password", POSTGRES::getPassword);
  }

  @Autowired protected Environment environment;

  protected HttpClient http;

  @BeforeEach
  void createClient() {
    http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
  }

  protected URI url(String path) {
    return URI.create("http://127.0.0.1:" + environment.getProperty("local.server.port") + path);
  }

  protected HttpResponse<String> get(String path) throws IOException, InterruptedException {
    return http.send(HttpRequest.newBuilder(url(path)).GET().build(), BodyHandlers.STRING);
  }

  protected HttpResponse<String> get(String path, Map<String, String> headers)
      throws IOException, InterruptedException {
    HttpRequest.Builder b = HttpRequest.newBuilder(url(path)).GET();
    headers.forEach(b::header);
    return http.send(b.build(), BodyHandlers.STRING);
  }

  /** POST with the client header the frontend always sends. */
  protected HttpResponse<String> post(String path) throws IOException, InterruptedException {
    return post(path, Map.of("X-CodeMentor-Client", "web"));
  }

  protected HttpResponse<String> post(String path, Map<String, String> headers)
      throws IOException, InterruptedException {
    HttpRequest.Builder b =
        HttpRequest.newBuilder(url(path)).POST(HttpRequest.BodyPublishers.noBody());
    headers.forEach(b::header);
    return http.send(b.build(), BodyHandlers.STRING);
  }

  private static final class BodyHandlers {
    static final HttpResponse.BodyHandler<String> STRING = HttpResponse.BodyHandlers.ofString();
  }
}
