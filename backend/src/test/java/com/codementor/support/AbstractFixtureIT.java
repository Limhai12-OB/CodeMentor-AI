package com.codementor.support;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.UUID;
import java.util.stream.Stream;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Integration tests that import a fixture project through the real API and wait for the job. */
public abstract class AbstractFixtureIT extends AbstractIntegrationTest {

  public final JsonMapper json = JsonMapper.builder().build();

  /**
   * Zips {@code src/test/resources/fixtures/{name}} with a top-level folder, like a user's archive.
   */
  protected static byte[] zipFixture(String name) throws IOException {
    return zipFixture(name, java.util.Map.of());
  }

  /** The fixture plus extra entries (path below the top folder → text content). */
  protected static byte[] zipFixture(String name, java.util.Map<String, String> extra)
      throws IOException {
    Path root = Path.of("src/test/resources/fixtures", name);
    ZipFixtures zip = ZipFixtures.zip();
    try (Stream<Path> files = Files.walk(root)) {
      for (Path f : files.filter(Files::isRegularFile).sorted().toList()) {
        zip.file(
            name + "/" + root.relativize(f).toString().replace('\\', '/'), Files.readAllBytes(f));
      }
    }
    extra.forEach((path, text) ->
        zip.file(name + "/" + path, text.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    return zip.bytes();
  }

  /** Uploads the archive and waits until the import job succeeds; returns the project id. */
  protected UUID importAndAwait(byte[] archive) throws Exception {
    String boundary = "----cm" + UUID.randomUUID();
    ByteArrayOutputStream body = new ByteArrayOutputStream();
    body.write(
        ("--"
                + boundary
                + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"fixture.zip\"\r\n"
                + "Content-Type: application/zip\r\n\r\n")
            .getBytes(StandardCharsets.UTF_8));
    body.write(archive);
    body.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
    HttpResponse<String> r =
        http.send(
            HttpRequest.newBuilder(url("/api/v1/imports/zip"))
                .header("X-CodeMentor-Client", "web")
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray()))
                .build(),
            HttpResponse.BodyHandlers.ofString());
    assertThat(r.statusCode()).as(r.body()).isEqualTo(202);
    JsonNode started = json.readTree(r.body());
    awaitJob(started.path("job").path("id").asString(), "SUCCEEDED");
    return UUID.fromString(started.path("project").path("id").asString());
  }

  /** Imports a fixture from {@code src/test/resources/fixtures} and waits until it is ready. */
  public UUID importFixture(String name) throws Exception {
    return importAndAwait(zipFixture(name));
  }

  protected JsonNode awaitJob(String jobId, String expected) throws Exception {
    long deadline = System.nanoTime() + Duration.ofSeconds(120).toNanos();
    while (System.nanoTime() < deadline) {
      JsonNode job = json.readTree(get("/api/v1/jobs/" + jobId).body());
      String status = job.path("status").asString();
      if (status.equals("SUCCEEDED") || status.equals("FAILED") || status.equals("CANCELLED")) {
        assertThat(status).as(job.toString()).isEqualTo(expected);
        return job;
      }
      Thread.sleep(100);
    }
    throw new AssertionError("job didn't finish");
  }

  public HttpResponse<String> send(
      String method, String path, String jsonBody, java.util.Map<String, String> headers)
      throws IOException, InterruptedException {
    HttpRequest.Builder b =
        HttpRequest.newBuilder(url(path))
            .header("Content-Type", "application/json")
            .header("X-CodeMentor-Client", "web")
            .method(method, HttpRequest.BodyPublishers.ofString(jsonBody));
    headers.forEach(b::header);
    return http.send(b.build(), HttpResponse.BodyHandlers.ofString());
  }

  /** A JSON string literal (quoted, escaped). */
  public String jsonString(String value) {
    return json.writeValueAsString(value);
  }

  public JsonNode getJson(String path) throws Exception {
    HttpResponse<String> r = get(path);
    assertThat(r.statusCode()).as(path + " " + r.body()).isEqualTo(200);
    return json.readTree(r.body());
  }
}
