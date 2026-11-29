package com.codementor.ingestion.internal;

import static com.codementor.support.ZipFixtures.zip;
import static org.assertj.core.api.Assertions.assertThat;

import com.codementor.support.AbstractIntegrationTest;
import com.codementor.support.FakeGithub;
import com.codementor.support.ZipFixtures;
import java.io.ByteArrayOutputStream;
import java.net.URLEncoder;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Project import end to end: HTTP API, job pipeline, database, workspace on disk (PRD AC-IMP-01…12,
 * SECURITY_ARCHITECTURE.md §3–7). GitHub is a local fake speaking the documented REST shapes.
 */
class ImportIT extends AbstractIntegrationTest {

  static final FakeGithub GITHUB = new FakeGithub();

  @DynamicPropertySource
  static void importProperties(DynamicPropertyRegistry registry) {
    registry.add("codementor.import.github.api-base", GITHUB::url);
    registry.add("codementor.import.github.download-hosts", () -> "127.0.0.1");
    registry.add("codementor.import.max-upload-bytes", () -> 2 * 1024 * 1024);
    registry.add("codementor.import.max-entries", () -> 500);
  }

  private final JsonMapper json = JsonMapper.builder().build();
  @Autowired JdbcClient jdbc;

  @BeforeEach
  void reset() {
    GITHUB.reset();
  }

  // ------------------------------------------------------------------ happy path

  static byte[] petshop() {
    return zip()
        .file("pom.xml", "<project><artifactId>petshop</artifactId></project>")
        .file(
            "src/main/java/com/acme/PetService.java",
            "package com.acme;\n\npublic class PetService {\n  private String key = \"AKIAIOSFODNN7EXAMPLE\";\n}\n")
        .file("src/test/java/com/acme/PetServiceTest.java", "class PetServiceTest {}\n")
        .file("web/src/App.tsx", "export default function App() { return null; }\n")
        .file("node_modules/react/index.js", "module.exports = {};\n")
        .file(".env", "DB_PASSWORD=hunter2hunter2\n")
        .file(
            "deploy/id_rsa",
            "-----BEGIN RSA PRIVATE KEY-----\nMIIEpAIBAAKCAQEA\n-----END RSA PRIVATE KEY-----\n")
        .file("README.md", "# Petshop\n")
        .bytes();
  }

  @Test
  void zipImportReachesReadyWithInventoryLanguagesAndMaskedSecrets() throws Exception {
    JsonNode started = body(upload(petshop(), "petshop.zip", "Pet shop"), 202);
    assertThat(started.path("project").path("status").asString()).isEqualTo("IMPORTING");
    UUID projectId = UUID.fromString(started.path("project").path("id").asString());
    JsonNode job = awaitJob(started.path("job").path("id").asString());
    assertThat(job.path("status").asString()).as(job.toString()).isEqualTo("SUCCEEDED");
    assertThat(job.path("counters").path("sensitiveFiles").asLong()).isEqualTo(2);

    JsonNode project = body(get("/api/v1/projects/" + projectId), 200);
    assertThat(project.path("status").asString()).isEqualTo("READY");
    assertThat(project.path("name").asString()).isEqualTo("Pet shop");
    assertThat(project.path("source").path("originalFilename").asString()).isEqualTo("petshop.zip");
    assertThat(project.path("counts").path("files").asInt()).isEqualTo(8);
    assertThat(project.path("counts").path("sensitive").asInt()).isEqualTo(2);
    assertThat(project.path("counts").path("sourceFiles").asInt()).isEqualTo(3);
    assertThat(project.path("languages").findValuesAsString("language"))
        .contains("java", "typescript");
    assertThat(project.path("primaryLanguages").toString()).contains("java");

    // tree: folders first, ignored node_modules flagged
    JsonNode root = body(get("/api/v1/projects/" + projectId + "/files/tree"), 200);
    assertThat(root.get(0).path("kind").asString()).isEqualTo("DIR");
    JsonNode nodeModules = find(root, "name", "node_modules");
    assertThat(nodeModules.path("flags").path("ignored").asString()).isEqualTo("DEFAULT_RULE");

    // AC-IMP-09: sensitive files have no content, AWS key masked
    JsonNode env = body(get(content(projectId, ".env")), 200);
    assertThat(env.path("sensitive").asBoolean()).isTrue();
    assertThat(env.path("content").isNull()).isTrue();
    JsonNode key = body(get(content(projectId, "deploy/id_rsa")), 200);
    assertThat(key.path("content").isNull()).isTrue();
    HttpResponse<String> service =
        get(content(projectId, "src/main/java/com/acme/PetService.java"));
    assertThat(service.body())
        .doesNotContain("AKIAIOSFODNN7EXAMPLE")
        .contains("«masked:AWS_ACCESS_KEY»");
    assertThat(service.body()).doesNotContain("hunter2");

    // ETag → 304
    String etag = service.headers().firstValue("ETag").orElseThrow();
    assertThat(
            get(
                    content(projectId, "src/main/java/com/acme/PetService.java"),
                    Map.of("If-None-Match", etag))
                .statusCode())
        .isEqualTo(304);

    // the archive upload was removed; files have no execute bit
    Path source = workspace(projectId).resolve("source");
    assertThat(workspace(projectId).resolve("tmp/upload.zip")).doesNotExist();
    assertThat(Files.isExecutable(source.resolve("src/main/java/com/acme/PetService.java")))
        .isFalse();
  }

  // ------------------------------------------------------------------ security: archives

  @Test
  void zipSlipFailsTheImportAndLeavesNothingBehind() throws Exception {
    String marker = "evil-" + UUID.randomUUID() + ".txt";
    byte[] archive =
        zip().file("ok.java", "class Ok {}").stored("../../" + marker, "pwned".getBytes()).bytes();
    JsonNode started = body(upload(archive, "slip.zip", null), 202);
    UUID projectId = UUID.fromString(started.path("project").path("id").asString());
    JsonNode job = awaitJob(started.path("job").path("id").asString());
    assertThat(job.path("status").asString()).isEqualTo("FAILED");
    assertThat(job.path("error").path("code").asString()).isEqualTo("ZIP_UNSAFE_PATH");
    assertThat(job.path("error").path("hint").asString()).isNotBlank();
    assertThat(get("/api/v1/projects/" + projectId).statusCode())
        .isEqualTo(404); // AC-IMP-02: no record remains
    assertThat(workspace(projectId)).doesNotExist();
    try (var all = Files.walk(dataDir())) {
      assertThat(all.filter(p -> p.getFileName().toString().equals(marker)).toList()).isEmpty();
    }
  }

  @Test
  void zipBombIsStoppedAndCleanedUp() throws Exception {
    JsonNode started =
        body(upload(zip().zeros("bomb.bin", 30 * 1024 * 1024).bytes(), "bomb.zip", null), 202);
    JsonNode job = awaitJob(started.path("job").path("id").asString());
    assertThat(job.path("error").path("code").asString()).isEqualTo("ZIP_BOMB_SUSPECTED");
    assertThat(workspace(UUID.fromString(started.path("project").path("id").asString())))
        .doesNotExist();
  }

  @Test
  void symlinksAreSkippedAndNestedArchivesStoredAsBinary() throws Exception {
    byte[] archive =
        zip()
            .file("A.java", "class A {}")
            .symlink("passwd", "/etc/passwd")
            .file("lib/inner.zip", zip().file("x", "y").bytes())
            .bytes();
    JsonNode started = body(upload(archive, "links.zip", null), 202);
    UUID projectId = UUID.fromString(started.path("project").path("id").asString());
    assertThat(awaitJob(started.path("job").path("id").asString()).path("status").asString())
        .isEqualTo("SUCCEEDED");
    assertThat(get(content(projectId, "passwd")).statusCode()).isEqualTo(404);
    JsonNode inner = body(get(content(projectId, "lib/inner.zip")), 200);
    assertThat(inner.path("binary").asBoolean()).isTrue();
    assertThat(inner.path("content").isNull()).isTrue();
    List<String> codes =
        jdbc.sql("SELECT code FROM processing_diagnostic WHERE project_id = :p")
            .param("p", projectId)
            .query(String.class)
            .list();
    assertThat(codes).contains("SYMLINK_SKIPPED", "NESTED_ARCHIVE");
  }

  @Test
  void limitsAreEnforcedWithSpecificCodes() throws Exception {
    // AC-IMP-05: over the upload limit (2 MB in this test) → 413 before any project exists
    byte[] random = new byte[3 * 1024 * 1024];
    new java.util.Random(1).nextBytes(random);
    HttpResponse<String> big = upload(zip().stored("big.bin", random).bytes(), "big.zip", null);
    assertThat(big.statusCode()).isEqualTo(413);
    assertThat(code(big)).isEqualTo("IMPORT_TOO_LARGE");
    // too many entries (500 in this test)
    ZipFixtures many = zip();
    for (int i = 0; i < 501; i++) many.file("f" + i + ".txt", "x");
    JsonNode started = body(upload(many.bytes(), "many.zip", null), 202);
    assertThat(
            awaitJob(started.path("job").path("id").asString())
                .path("error")
                .path("code")
                .asString())
        .isEqualTo("ZIP_TOO_MANY_ENTRIES");
    // not a ZIP (signature check, extension not trusted) → 415
    HttpResponse<String> notZip = upload("#!/bin/sh\nrm -rf /\n".getBytes(), "fake.zip", null);
    assertThat(notZip.statusCode()).isEqualTo(415);
    assertThat(code(notZip)).isEqualTo("ZIP_INVALID");
    long count =
        jdbc.sql("SELECT count(*) FROM project WHERE original_filename IN ('big.zip','fake.zip')")
            .query(Long.class)
            .single();
    assertThat(count).isZero();
  }

  @Test
  void repositoryScriptsAreNeverExecuted() throws Exception {
    Path marker = Files.createTempDirectory("cm-exec-").resolve("pwned");
    byte[] archive =
        zip()
            .file(
                "package.json",
                "{\"scripts\":{\"preinstall\":\"touch "
                    + marker
                    + "\",\"postinstall\":\"touch "
                    + marker
                    + "\"}}")
            .file("gradlew", "#!/bin/sh\ntouch " + marker + "\n")
            .file("mvnw", "#!/bin/sh\ntouch " + marker + "\n")
            .file("build.gradle", "task x { exec { commandLine 'touch', '" + marker + "' } }")
            .file(".git/hooks/post-checkout", "#!/bin/sh\ntouch " + marker + "\n")
            .file("src/index.js", "require('child_process').execSync('touch " + marker + "')\n")
            .bytes();
    JsonNode started = body(upload(archive, "scripts.zip", null), 202);
    UUID projectId = UUID.fromString(started.path("project").path("id").asString());
    assertThat(awaitJob(started.path("job").path("id").asString()).path("status").asString())
        .isEqualTo("SUCCEEDED");
    assertThat(marker).doesNotExist();
    assertThat(Files.isExecutable(workspace(projectId).resolve("source/gradlew"))).isFalse();
  }

  // ------------------------------------------------------------------ files API boundaries

  @Test
  void filesApiRejectsTraversalAndUninventoriedPaths() throws Exception {
    JsonNode started = body(upload(petshop(), "p.zip", null), 202);
    UUID projectId = UUID.fromString(started.path("project").path("id").asString());
    awaitJob(started.path("job").path("id").asString());
    for (String path :
        List.of("../../../etc/passwd", "/etc/passwd", "src/../../x", "C:/Windows/win.ini")) {
      HttpResponse<String> r = get(content(projectId, path));
      assertThat(r.statusCode()).as(path).isEqualTo(400);
      assertThat(code(r)).isEqualTo("PATH_INVALID");
    }
    assertThat(get(content(projectId, "does/not/exist.java")).statusCode()).isEqualTo(404);
    // a file placed into the workspace later isn't served (not in the inventory)
    Files.writeString(workspace(projectId).resolve("source/planted.txt"), "x");
    assertThat(get(content(projectId, "planted.txt")).statusCode()).isEqualTo(404);
    assertThat(get(content(UUID.randomUUID(), "README.md")).statusCode()).isEqualTo(404);
  }

  // ------------------------------------------------------------------ duplicates, list, rename,
  // delete

  @Test
  void duplicatesAreDetectedAndReimportCreatesASeparateProject() throws Exception {
    byte[] archive = zip().file("Dup.java", "class Dup {}").bytes();
    String sha = sha256(archive);
    JsonNode first = body(upload(archive, "dup.zip", null), 202);
    awaitJob(first.path("job").path("id").asString());
    JsonNode dups = body(get("/api/v1/imports/duplicates?archiveSha256=" + sha), 200);
    assertThat(dups.path("duplicates").findValuesAsString("id"))
        .contains(first.path("project").path("id").asString());
    JsonNode second = body(upload(archive, "dup.zip", null), 202);
    assertThat(second.path("project").path("id").asString())
        .isNotEqualTo(first.path("project").path("id").asString());
    awaitJob(second.path("job").path("id").asString());
    assertThat(
            body(get("/api/v1/projects/" + first.path("project").path("id").asString()), 200)
                .path("status")
                .asString())
        .isEqualTo("READY");
  }

  @Test
  void listRenameAndTypedDelete() throws Exception {
    JsonNode started =
        body(upload(zip().file("A.java", "class A {}").bytes(), "a.zip", "Delete me"), 202);
    String id = started.path("project").path("id").asString();
    awaitJob(started.path("job").path("id").asString());

    JsonNode page = body(get("/api/v1/projects?size=100&sort=createdAt,desc"), 200);
    assertThat(page.path("items").findValuesAsString("id")).contains(id);
    assertThat(page.path("totalItems").asLong()).isGreaterThanOrEqualTo(1);
    assertThat(get("/api/v1/projects?sort=evil;drop").statusCode()).isEqualTo(400);

    JsonNode renamed = body(send("PATCH", "/api/v1/projects/" + id, "{\"name\":\"Renamed\"}"), 200);
    assertThat(renamed.path("name").asString()).isEqualTo("Renamed");
    assertThat(send("POST", "/api/v1/projects/" + id + "/opened", "").statusCode()).isEqualTo(204);

    assertThat(code(send("DELETE", "/api/v1/projects/" + id, "")))
        .isEqualTo("CONFIRMATION_REQUIRED");
    assertThat(code(send("DELETE", "/api/v1/projects/" + id + "?confirmName=renamed", "")))
        .isEqualTo("CONFIRMATION_REQUIRED");
    assertThat(send("DELETE", "/api/v1/projects/" + id + "?confirmName=Renamed", "").statusCode())
        .isEqualTo(204);
    assertThat(get("/api/v1/projects/" + id).statusCode()).isEqualTo(404);
    assertThat(workspace(UUID.fromString(id))).doesNotExist();
    assertThat(
            jdbc.sql("SELECT count(*) FROM project_file WHERE project_id = :p")
                .param("p", UUID.fromString(id))
                .query(Long.class)
                .single())
        .isZero();
  }

  // ------------------------------------------------------------------ GitHub

  @Test
  void githubImportResolvesDownloadsStripsTopFolderAndRecordsTheCommit() throws Exception {
    GITHUB.zipball(
        zip()
            .dir("octo-hello-0123456/")
            .file("octo-hello-0123456/src/Hello.java", "class Hello {}")
            .bytes());
    JsonNode resolved =
        body(
            send(
                "POST",
                "/api/v1/imports/github/resolve",
                "{\"url\":\"https://github.com/octo/hello\"}"),
            200);
    assertThat(resolved.path("commitSha").asString()).isEqualTo(FakeGithub.SHA);
    assertThat(resolved.path("defaultBranch").asString()).isEqualTo("main");
    JsonNode started =
        body(
            send(
                "POST",
                "/api/v1/imports/github",
                "{\"url\":\"https://github.com/octo/hello\",\"commitSha\":\""
                    + FakeGithub.SHA
                    + "\"}"),
            202);
    String id = started.path("project").path("id").asString();
    assertThat(awaitJob(started.path("job").path("id").asString()).path("status").asString())
        .isEqualTo("SUCCEEDED");
    JsonNode project = body(get("/api/v1/projects/" + id), 200);
    assertThat(project.path("source").path("url").asString())
        .isEqualTo("https://github.com/octo/hello");
    assertThat(project.path("source").path("commitSha").asString()).isEqualTo(FakeGithub.SHA);
    assertThat(project.path("source").path("archiveSha256").asString()).hasSize(64);
    assertThat(
            body(get(content(UUID.fromString(id), "src/Hello.java")), 200)
                .path("content")
                .asString())
        .isEqualTo("class Hello {}");
    // duplicate lookup by commit
    JsonNode dups =
        body(
            get(
                "/api/v1/imports/duplicates?githubUrl="
                    + enc("https://github.com/octo/hello")
                    + "&commitSha="
                    + FakeGithub.SHA),
            200);
    assertThat(dups.path("duplicates").findValuesAsString("id")).contains(id);
  }

  @Test
  void invalidGithubUrlsAreRejectedWithoutAnyNetworkCall() throws Exception {
    for (String url :
        List.of(
            "http://github.com/a/b",
            "https://github.com.evil.com/a/b",
            "https://gist.github.com/x",
            "file:///etc/passwd",
            "https://169.254.169.254/",
            "https://github.com/a/b?x=1")) {
      HttpResponse<String> r =
          send("POST", "/api/v1/imports/github/resolve", "{\"url\":\"" + url + "\"}");
      assertThat(r.statusCode()).as(url).isEqualTo(422);
      assertThat(code(r)).isEqualTo("GITHUB_URL_INVALID");
      assertThat(code(send("POST", "/api/v1/imports/github", "{\"url\":\"" + url + "\"}")))
          .isEqualTo("GITHUB_URL_INVALID");
    }
    assertThat(GITHUB.requests()).isZero(); // AC-IMP-07
  }

  @Test
  void githubErrorsMapToClearMessages() throws Exception {
    GITHUB.mode(FakeGithub.Mode.NOT_FOUND);
    HttpResponse<String> notFound =
        send(
            "POST",
            "/api/v1/imports/github/resolve",
            "{\"url\":\"https://github.com/octo/private\"}");
    assertThat(notFound.statusCode()).isEqualTo(404);
    assertThat(j(notFound).path("detail").asString()).contains("not found").contains("private");

    GITHUB.mode(FakeGithub.Mode.RATE_LIMITED);
    HttpResponse<String> limited =
        send(
            "POST",
            "/api/v1/imports/github/resolve",
            "{\"url\":\"https://github.com/octo/hello\"}");
    assertThat(limited.statusCode()).isEqualTo(429);
    assertThat(j(limited).path("detail").asString()).contains("rate limit").contains("min");
    assertThat(j(limited).path("retryAfterSeconds").asLong()).isBetween(500L, 700L);
  }

  @Test
  void downloadRedirectToAForeignHostIsRefused() throws Exception {
    GITHUB.mode(FakeGithub.Mode.REDIRECT_TO_FOREIGN_HOST);
    JsonNode started =
        body(
            send(
                "POST",
                "/api/v1/imports/github",
                "{\"url\":\"https://github.com/octo/hello\",\"commitSha\":\""
                    + FakeGithub.SHA
                    + "\"}"),
            202);
    JsonNode job = awaitJob(started.path("job").path("id").asString());
    assertThat(job.path("error").path("code").asString()).isEqualTo("GITHUB_UNAVAILABLE");
    assertThat(job.path("error").path("detail").asString()).contains("unexpected address");
    assertThat(
            get("/api/v1/projects/" + started.path("project").path("id").asString()).statusCode())
        .isEqualTo(404);
  }

  @Test
  void cancellingAnImportRemovesAllPartialData() throws Exception {
    GITHUB.zipball(zip().file("x/A.java", "class A {}").bytes());
    GITHUB.holdDownload();
    JsonNode started =
        body(
            send(
                "POST",
                "/api/v1/imports/github",
                "{\"url\":\"https://github.com/octo/hello\",\"commitSha\":\""
                    + FakeGithub.SHA
                    + "\"}"),
            202);
    String jobId = started.path("job").path("id").asString();
    UUID projectId = UUID.fromString(started.path("project").path("id").asString());
    assertThat(GITHUB.awaitDownloadStarted()).isTrue();
    assertThat(send("POST", "/api/v1/jobs/" + jobId + "/cancel", "").statusCode()).isLessThan(300);
    GITHUB.release();
    JsonNode job = awaitJob(jobId);
    assertThat(job.path("status").asString()).isEqualTo("CANCELLED"); // AC-IMP-10
    assertThat(get("/api/v1/projects/" + projectId).statusCode()).isEqualTo(404);
    assertThat(workspace(projectId)).doesNotExist();
  }

  // ------------------------------------------------------------------ helpers

  private HttpResponse<String> upload(byte[] file, String filename, String name) throws Exception {
    String boundary = "----cm" + UUID.randomUUID();
    ByteArrayOutputStream body = new ByteArrayOutputStream();
    body.write(
        ("--"
                + boundary
                + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\""
                + filename
                + "\"\r\nContent-Type: application/zip\r\n\r\n")
            .getBytes(StandardCharsets.UTF_8));
    body.write(file);
    body.write("\r\n".getBytes());
    if (name != null) {
      body.write(
          ("--"
                  + boundary
                  + "\r\nContent-Disposition: form-data; name=\"name\"\r\n\r\n"
                  + name
                  + "\r\n")
              .getBytes(StandardCharsets.UTF_8));
    }
    body.write(("--" + boundary + "--\r\n").getBytes());
    HttpRequest request =
        HttpRequest.newBuilder(url("/api/v1/imports/zip"))
            .header("X-CodeMentor-Client", "web")
            .header("Content-Type", "multipart/form-data; boundary=" + boundary)
            .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray()))
            .build();
    return http.send(request, HttpResponse.BodyHandlers.ofString());
  }

  private HttpResponse<String> send(String method, String path, String body) throws Exception {
    HttpRequest request =
        HttpRequest.newBuilder(url(path))
            .header("X-CodeMentor-Client", "web")
            .header("Content-Type", "application/json")
            .method(
                method,
                body.isEmpty()
                    ? HttpRequest.BodyPublishers.noBody()
                    : HttpRequest.BodyPublishers.ofString(body))
            .build();
    return http.send(request, HttpResponse.BodyHandlers.ofString());
  }

  private JsonNode awaitJob(String jobId) throws Exception {
    long deadline = System.nanoTime() + Duration.ofSeconds(60).toNanos();
    JsonNode job;
    do {
      job = j(get("/api/v1/jobs/" + jobId));
      String s = job.path("status").asString();
      if (s.equals("SUCCEEDED")
          || s.equals("FAILED")
          || s.equals("CANCELLED")
          || s.equals("INTERRUPTED")) {
        return job;
      }
      Thread.sleep(100);
    } while (System.nanoTime() < deadline);
    throw new AssertionError("job didn't finish: " + job);
  }

  private Path dataDir() {
    return Path.of(environment.getProperty("codementor.data-dir"));
  }

  private Path workspace(UUID projectId) {
    return dataDir().resolve("projects").resolve(projectId.toString());
  }

  private static String content(UUID projectId, String path) {
    return "/api/v1/projects/" + projectId + "/files/content?path=" + enc(path);
  }

  private static String enc(String s) {
    return URLEncoder.encode(s, StandardCharsets.UTF_8);
  }

  private JsonNode j(HttpResponse<String> r) {
    return json.readTree(r.body());
  }

  private JsonNode body(HttpResponse<String> r, int status) {
    assertThat(r.statusCode()).as(r.body()).isEqualTo(status);
    return json.readTree(r.body());
  }

  private String code(HttpResponse<String> r) {
    assertThat(r.statusCode()).as(r.body()).isGreaterThanOrEqualTo(400);
    return json.readTree(r.body()).path("code").asString();
  }

  private static JsonNode find(JsonNode array, String field, String value) {
    for (JsonNode n : array) {
      if (n.path(field).asString().equals(value)) return n;
    }
    throw new AssertionError("no " + field + "=" + value + " in " + array);
  }

  private static String sha256(byte[] bytes) throws Exception {
    return java.util.HexFormat.of()
        .formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes));
  }
}
