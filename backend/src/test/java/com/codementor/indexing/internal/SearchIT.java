package com.codementor.indexing.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.codementor.support.AbstractFixtureIT;
import com.codementor.support.FakeOllama;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.JsonNode;

/**
 * Indexing + search end to end on {@code spring-petshop} with a deterministic fake embedding model
 * (P4-14…P4-20, P4-23; FR-033…FR-039, AC-INT-05, AC-INT-07, NFR-033).
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class SearchIT extends AbstractFixtureIT {

  static final FakeOllama OLLAMA = new FakeOllama();
  static final String BASE = "spring-petshop/src/main/java/com/acme/petshop/";
  static UUID project;

  @Autowired JdbcClient jdbc;
  @Autowired org.springframework.context.ApplicationEventPublisher events;
  @Autowired org.springframework.transaction.support.TransactionTemplate tx;

  @AfterAll
  static void stop() {
    OLLAMA.close();
  }

  @BeforeEach
  void importOnce() throws Exception {
    if (project != null) return;
    OLLAMA.setDown(false);
    pointAiAt(OLLAMA.url());
    project =
        importAndAwait(
            zipFixture(
                "spring-petshop",
                Map.of(
                    ".env",
                    "PETSHOP_API_TOKEN=fake-token-for-tests-0042\n",
                    "docs/ARCHITECTURE.md",
                    "# Architecture\n\nOwners register their pets. Visits are booked by the clinic.\n\n## Persistence\n\nRepositories store data with Spring Data JPA.\n")));
    awaitIndexReady(project, null);
  }

  private void pointAiAt(String baseUrl) throws Exception {
    // No If-Match: last write wins (other test classes share the settings row).
    HttpResponse<String> put =
        send("PUT", "/api/v1/ai/connection", "{\"baseUrl\":\"" + baseUrl + "\"}", Map.of());
    assertThat(put.statusCode()).as(put.body()).isEqualTo(200);
  }

  private HttpResponse<String> delete(UUID p) throws Exception {
    String name = getJson("/api/v1/projects/" + p).path("name").asString();
    return send(
        "DELETE",
        "/api/v1/projects/"
            + p
            + "?confirmName="
            + java.net.URLEncoder.encode(name, java.nio.charset.StandardCharsets.UTF_8),
        "",
        Map.of());
  }

  private JsonNode status(UUID p) throws Exception {
    return getJson("/api/v1/projects/" + p + "/analysis/status");
  }

  /** Waits until the index is READY (and, if given, a different version than {@code previous}). */
  private JsonNode awaitIndexReady(UUID p, String previous) throws Exception {
    long deadline = System.currentTimeMillis() + 90_000;
    JsonNode s = status(p);
    while (System.currentTimeMillis() < deadline) {
      s = status(p);
      boolean ready =
          s.path("index").path("state").asString().equals("READY") && s.path("activeJob").isNull();
      if (ready
          && (previous == null || !previous.equals(s.path("index").path("versionId").asString())))
        return s;
      Thread.sleep(200);
    }
    throw new AssertionError("index not ready: " + s);
  }

  private JsonNode search(String body) throws Exception {
    HttpResponse<String> r =
        send("POST", "/api/v1/projects/" + project + "/search", body, Map.of());
    assertThat(r.statusCode()).as(r.body()).isEqualTo(200);
    return json.readTree(r.body());
  }

  private static List<String> paths(JsonNode response) {
    List<String> out = new ArrayList<>();
    response.path("items").forEach(i -> out.add(i.path("path").asString()));
    return out;
  }

  @Test
  @Order(1)
  void statusReportsAFullyEmbeddedIndex() throws Exception {
    JsonNode s = status(project);
    assertThat(s.path("projectStatus").asString()).isEqualTo("READY");
    assertThat(s.path("analysis").path("state").asString()).isEqualTo("DONE");
    JsonNode files = s.path("analysis").path("files");
    assertThat(files.path("failed").asLong() + files.path("partial").asLong())
        .isEqualTo(1); // legacy/Broken.java
    JsonNode index = s.path("index");
    assertThat(index.path("embeddingModel").asString()).isEqualTo("bge-m3:latest");
    assertThat(index.path("embeddingDim").asInt()).isEqualTo(1024);
    assertThat(index.path("chunksTotal").asLong()).isPositive();
    assertThat(index.path("chunksEmbedded").asLong()).isEqualTo(index.path("chunksTotal").asLong());
    assertThat(index.path("semanticCoverage").asDouble()).isEqualTo(1.0);
    assertThat(index.path("sensitiveFiles").asLong())
        .as(
            jdbc.sql(
                    "SELECT path || ' ignore=' || coalesce(ignore_reason,'-') || ' sensitive=' || coalesce(sensitive_reason,'-')"
                        + " FROM project_file WHERE project_id = :p AND path LIKE '%.env%'")
                .param("p", project)
                .query(String.class)
                .list()
                .toString())
        .isEqualTo(1);
    assertThat(index.path("lastIndexedAt").isNull()).isFalse();
  }

  @Test
  @Order(2)
  void sensitiveFilesAndSecretsNeverReachTheIndex() {
    long fromSensitive =
        jdbc.sql(
                "SELECT count(*) FROM chunk c JOIN project_file f ON f.id = c.file_id WHERE c.project_id = :p AND f.is_sensitive")
            .param("p", project)
            .query(Long.class)
            .single();
    assertThat(fromSensitive).isZero();
    long leaked =
        jdbc.sql(
                "SELECT count(*) FROM chunk WHERE project_id = :p AND (content LIKE '%fake-token-for-tests%' OR header LIKE '%fake-token-for-tests%')")
            .param("p", project)
            .query(Long.class)
            .single();
    assertThat(leaked).isZero();
  }

  @Test
  @Order(2)
  void vectorQueriesUseTheIntendedPlans() {
    // INDEXING_STRATEGY §4.2–4.3 (P4-14, P4-19): the cast form + dim predicate matches the partial
    // HNSW index; the uncast exact form deliberately doesn't (filters by version, exact distances).
    String qv = "'[" + "0,".repeat(1023) + "1]'";
    // Without the selective version filter (large-index path) the cast + dim predicate must match
    // the index.
    String hnsw =
        explain(
            "SELECT ce.chunk_id FROM chunk_embedding ce WHERE ce.dim = 1024 ORDER BY (ce.embedding::vector(1024)) <=> "
                + qv
                + "::vector(1024) LIMIT 40");
    assertThat(hnsw).contains("ix_ce_hnsw_1024");
    String exact =
        explain(
            "SELECT ce.chunk_id FROM chunk_embedding ce WHERE ce.dim = 1024 AND ce.index_version_id = (SELECT active_index_version_id FROM project WHERE id = '"
                + project
                + "') ORDER BY ce.embedding <=> "
                + qv
                + "::vector LIMIT 40");
    assertThat(exact).doesNotContain("ix_ce_hnsw_1024");
    String keyword = explain("SELECT id FROM chunk WHERE tsv @@ to_tsquery('simple', 'pets')");
    assertThat(keyword).contains("ix_chunk_tsv");
  }

  private String explain(String sql) {
    return tx.execute(status -> {
      jdbc.sql("SET LOCAL enable_seqscan = off").update();
      return String.join("\n", jdbc.sql("EXPLAIN " + sql).query(String.class).list());
    });
  }

  @Test
  @Order(3)
  void keywordSearchMatchesSplitIdentifiers() throws Exception {
    // AC-INT-05: "pets of" finds petsOf through the identifier splitter.
    JsonNode r = search("{\"query\":\"pets of\",\"mode\":\"KEYWORD\"}");
    assertThat(r.path("effectiveMode").asString()).isEqualTo("KEYWORD");
    JsonNode top = r.path("items").get(0);
    assertThat(top.path("path").asString()).isEqualTo(BASE + "service/PetService.java");
    // PetService fits in one chunk (≤ 400 tokens), so the hit is the whole type, containing petsOf.
    assertThat(top.path("symbol").path("name").asString()).isEqualTo("PetService");
    assertThat(top.path("snippet").asString()).contains("petsOf");
    assertThat(top.path("highlights").size()).isPositive();
    JsonNode h = top.path("highlights").get(0);
    String line =
        top.path("snippet")
            .asString()
            .split("\n")[h.path("line").asInt() - top.path("startLine").asInt()];
    assertThat(
            line.substring(h.path("startCol").asInt() - 1, h.path("endCol").asInt() - 1)
                .toLowerCase())
        .isIn("pets", "of", "owner");
    // Prose is stemmed: "booking" finds "booked" in the Markdown section.
    assertThat(paths(search("{\"query\":\"booking visits\",\"mode\":\"KEYWORD\"}")))
        .contains("spring-petshop/docs/ARCHITECTURE.md");
  }

  @Test
  @Order(4)
  void hybridSearchFusesKeywordSemanticAndSymbolHits() throws Exception {
    JsonNode r = search("{\"query\":\"PetService addPet\"}");
    assertThat(r.path("effectiveMode").asString()).isEqualTo("HYBRID");
    assertThat(r.path("semanticCoverage").asDouble()).isEqualTo(1.0);
    JsonNode top = r.path("items").get(0);
    assertThat(top.path("matchType").asString()).isEqualTo("SYMBOL");
    assertThat(top.path("symbol").path("name").asString()).isIn("addPet", "PetService");
    List<String> types = new ArrayList<>();
    r.path("items").forEach(i -> types.add(i.path("matchType").asString()));
    assertThat(types).contains("BOTH");

    JsonNode semantic = search("{\"query\":\"register pets for an owner\",\"mode\":\"SEMANTIC\"}");
    assertThat(semantic.path("effectiveMode").asString()).isEqualTo("SEMANTIC");
    assertThat(semantic.path("items").size()).isPositive();
    semantic
        .path("items")
        .forEach(i -> assertThat(i.path("matchType").asString()).isEqualTo("SEMANTIC"));
  }

  @Test
  @Order(5)
  void filtersAndPagingApplyAndInputIsValidated() throws Exception {
    JsonNode web = search("{\"query\":\"pet\",\"filters\":{\"pathPrefix\":\"" + BASE + "web/\"}}");
    assertThat(paths(web)).isNotEmpty().allSatisfy(p -> assertThat(p).startsWith(BASE + "web/"));
    JsonNode md = search("{\"query\":\"owners\",\"filters\":{\"languages\":[\"markdown\"]}}");
    assertThat(paths(md)).isNotEmpty().allSatisfy(p -> assertThat(p).endsWith(".md"));
    JsonNode services =
        search(
            "{\"query\":\"pet\",\"filters\":{\"roles\":[\"SPRING_SERVICE\"],\"symbolKinds\":[\"CLASS\"]}}");
    assertThat(paths(services)).isNotEmpty().allSatisfy(p -> assertThat(p).contains("/service/"));
    // A LIKE wildcard in the prefix is literal.
    assertThat(
            search("{\"query\":\"pet\",\"filters\":{\"pathPrefix\":\"%\"}}").path("items").size())
        .isZero();

    JsonNode page0 = search("{\"query\":\"pet\",\"size\":2}");
    JsonNode page1 = search("{\"query\":\"pet\",\"size\":2,\"page\":1}");
    assertThat(page0.path("totalItems").asLong()).isGreaterThan(2);
    assertThat(page0.path("items").get(0).path("chunkId").asString())
        .isNotEqualTo(page1.path("items").get(0).path("chunkId").asString());

    String api = "/api/v1/projects/" + project + "/search";
    assertThat(send("POST", api, "{\"query\":\"\"}", Map.of()).statusCode()).isEqualTo(400);
    assertThat(send("POST", api, "{\"query\":\"x\",\"size\":51}", Map.of()).statusCode())
        .isEqualTo(400);
    assertThat(send("POST", api, "{\"query\":\"x\",\"mode\":\"FUZZY\"}", Map.of()).statusCode())
        .isEqualTo(400);
    assertThat(
            send(
                    "POST",
                    "/api/v1/projects/" + UUID.randomUUID() + "/search",
                    "{\"query\":\"x\"}",
                    Map.of())
                .statusCode())
        .isEqualTo(404);
  }

  @Test
  @Order(6)
  void searchIsIsolatedPerProject() throws Exception {
    // AC-INT-07: another project's chunks never appear.
    UUID other =
        importAndAwait(
            zipFixture(
                "spring-petshop", Map.of("extra/Zebra.md", "# Zebra\n\nunicornzebra stripes\n")));
    awaitIndexReady(other, null);
    assertThat(search("{\"query\":\"unicornzebra\"}").path("items").size()).isZero();
    HttpResponse<String> theirs =
        send(
            "POST",
            "/api/v1/projects/" + other + "/search",
            "{\"query\":\"unicornzebra\"}",
            Map.of());
    assertThat(json.readTree(theirs.body()).path("items").size()).isEqualTo(1);
    assertThat(delete(other).statusCode()).isEqualTo(204);
  }

  @Test
  @Order(7)
  void relatedSymbolsListStructuralNeighboursFirstThenSimilarCode() throws Exception {
    String id =
        jdbc.sql(
                "SELECT id FROM symbol WHERE project_id = :p AND qualified_name = 'com.acme.petshop.service.PetService#addPet(Long,Pet)'")
            .param("p", project)
            .query(String.class)
            .single();
    JsonNode related =
        getJson("/api/v1/projects/" + project + "/symbols/" + id + "/related?limit=8");
    assertThat(related.size()).isEqualTo(8);
    assertThat(related.get(0).path("reason").path("kind").asString()).isEqualTo("STRUCTURAL");
    List<String> kinds = new ArrayList<>();
    related.forEach(r -> kinds.add(r.path("reason").path("kind").asString()));
    assertThat(kinds).contains("SIMILAR_CODE");
    assertThat(kinds.indexOf("SIMILAR_CODE")).isGreaterThan(kinds.lastIndexOf("STRUCTURAL"));
    List<String> names = new ArrayList<>();
    related.forEach(r -> names.add(r.path("symbol").path("name").asString()));
    assertThat(names).contains("add", "find"); // caller PetController#add, callee OwnerService#find
    assertThat(
            get("/api/v1/projects/" + project + "/symbols/" + UUID.randomUUID() + "/related")
                .statusCode())
        .isEqualTo(404);
    assertThat(
            get("/api/v1/projects/" + project + "/symbols/" + id + "/related?limit=21")
                .statusCode())
        .isEqualTo(400);
  }

  @Test
  @Order(8)
  void rebuildingTheIndexSwapsAtomicallyAndReusesTheEmbeddingCache() throws Exception {
    String before = status(project).path("index").path("versionId").asString();
    int embedCallsBefore = OLLAMA.requests("/api/embed").size();
    String api = "/api/v1/projects/" + project + "/analysis";
    HttpResponse<String> started =
        send("POST", api, "{\"mode\":\"INCREMENTAL\",\"scope\":\"INDEX_ONLY\"}", Map.of());
    assertThat(started.statusCode()).as(started.body()).isEqualTo(202);
    assertThat(json.readTree(started.body()).path("job").path("type").asString())
        .isEqualTo("REINDEX");
    // A second trigger while the job is active is refused.
    HttpResponse<String> again =
        send("POST", api, "{\"mode\":\"INCREMENTAL\",\"scope\":\"INDEX_ONLY\"}", Map.of());
    if (again.statusCode() != 202) assertThat(again.statusCode()).isEqualTo(409);
    // Until the swap, search keeps reading the previous version.
    assertThat(search("{\"query\":\"petsOf\"}").path("items").size()).isPositive();

    JsonNode after = awaitIndexReady(project, before);
    assertThat(after.path("index").path("versionId").asString()).isNotEqualTo(before);
    long versions =
        jdbc.sql("SELECT count(*) FROM index_version WHERE project_id = :p")
            .param("p", project)
            .query(Long.class)
            .single();
    assertThat(versions).isEqualTo(1); // superseded version deleted after the swap
    // Same content, same model digest: every vector came from the cache.
    List<JsonNode> calls = OLLAMA.requests("/api/embed");
    // Only query embeddings (one input each, from the searches above) reached the model.
    assertThat(calls.subList(embedCallsBefore, calls.size()))
        .allSatisfy(c -> assertThat(c.path("input").size()).isEqualTo(1));
  }

  @Test
  @Order(9)
  void reanalysisRebuildsFactsAndIndex() throws Exception {
    String before = status(project).path("index").path("versionId").asString();
    HttpResponse<String> started =
        send(
            "POST",
            "/api/v1/projects/" + project + "/analysis",
            "{\"mode\":\"FULL\",\"scope\":\"ANALYSIS_AND_INDEX\"}",
            Map.of());
    assertThat(started.statusCode()).as(started.body()).isEqualTo(202);
    awaitJob(json.readTree(started.body()).path("job").path("id").asString(), "SUCCEEDED");
    JsonNode after = awaitIndexReady(project, before);
    assertThat(after.path("projectStatus").asString()).isEqualTo("READY");
    assertThat(search("{\"query\":\"petsOf\",\"mode\":\"KEYWORD\"}").path("items").size())
        .isPositive();
    assertThat(
            send(
                    "POST",
                    "/api/v1/projects/" + project + "/analysis",
                    "{\"mode\":\"SOME\",\"scope\":\"INDEX_ONLY\"}",
                    Map.of())
                .statusCode())
        .isEqualTo(400);
  }

  @Test
  @Order(10)
  void withoutOllamaSearchFallsBackToKeywordsAndEmbeddingFailsCleanly() throws Exception {
    OLLAMA.setDown(true);
    try {
      JsonNode r = search("{\"query\":\"pets of owner\",\"mode\":\"SEMANTIC\"}");
      assertThat(r.path("effectiveMode").asString()).isEqualTo("KEYWORD_ONLY");
      assertThat(r.path("items").size()).isPositive();

      // Force cache misses: with every vector cached, a rebuild legitimately succeeds offline.
      jdbc.sql("DELETE FROM embedding_cache").update();
      HttpResponse<String> started =
          send(
              "POST",
              "/api/v1/projects/" + project + "/analysis",
              "{\"mode\":\"INCREMENTAL\",\"scope\":\"INDEX_ONLY\"}",
              Map.of());
      JsonNode job =
          awaitJob(json.readTree(started.body()).path("job").path("id").asString(), "FAILED");
      assertThat(job.path("error").path("code").asString()).isEqualTo("AI_UNAVAILABLE");
      JsonNode s = status(project);
      assertThat(s.path("projectStatus").asString()).isEqualTo("READY");
      // The READY version is still active; the unfinished build is searchable only by keyword.
      assertThat(s.path("index").path("state").asString()).isEqualTo("READY");
      assertThat(search("{\"query\":\"petsOf\",\"mode\":\"KEYWORD\"}").path("items").size())
          .isPositive();
    } finally {
      OLLAMA.setDown(false);
    }
  }

  @Test
  @Order(11)
  void aNewEmbeddingModelMarksIndexesStaleButTheyStaySearchable_AC_AI_05() throws Exception {
    List<UUID> ready =
        jdbc.sql("SELECT id FROM index_version WHERE status = 'READY'").query(UUID.class).list();
    try {
      events.publishEvent(
          new com.codementor.ai.EmbeddingModelChanged("bge-m3:latest", "other-embed:latest", 768));
      assertThat(status(project).path("index").path("state").asString()).isEqualTo("STALE");
      // Until it is re-indexed, the stale index still answers searches.
      assertThat(paths(search("{\"query\":\"pets of\",\"mode\":\"KEYWORD\"}")))
          .anyMatch(path -> path.endsWith("PetService.java"));
    } finally {
      // Other test classes share this database: restore exactly what was READY.
      for (UUID id : ready)
        jdbc.sql("UPDATE index_version SET status = 'READY' WHERE id = :id")
            .param("id", id)
            .update();
    }
  }

  @Test
  @Order(12)
  void cachesCanBeClearedWithConfirmationAndSearchKeepsWorking_P10_14() throws Exception {
    // A known entry, so the test doesn't depend on what earlier tests left in the cache.
    jdbc.sql(
            "INSERT INTO embedding_cache (content_sha256, model, dim, embedding) VALUES (repeat('d', 64), 'p10-14', 3, '[1,2,3]') ON CONFLICT DO NOTHING")
        .update();
    JsonNode before = getJson("/api/v1/system/caches");
    assertThat(before.path("embeddingEntries").asLong()).isPositive();
    assertThat(before.path("analysisEntries").asLong()).isPositive();
    HttpResponse<String> unconfirmed = send("POST", "/api/v1/system/caches/clear", "{}", Map.of());
    assertThat(unconfirmed.statusCode()).isEqualTo(409);
    assertThat(getJson("/api/v1/system/caches").path("embeddingEntries").asLong())
        .isEqualTo(before.path("embeddingEntries").asLong());
    HttpResponse<String> cleared =
        send("POST", "/api/v1/system/caches/clear", "{\"confirm\":true}", Map.of());
    assertThat(cleared.statusCode()).as(cleared.body()).isEqualTo(200);
    JsonNode after = json.readTree(cleared.body());
    assertThat(after.path("embeddingEntries").asLong()).isZero();
    assertThat(after.path("analysisEntries").asLong()).isZero();
    // Indexes keep their own vectors: semantic and keyword search still answer.
    assertThat(paths(search("{\"query\":\"PetService addPet\"}"))).isNotEmpty();
    assertThat(paths(search("{\"query\":\"pets of\",\"mode\":\"KEYWORD\"}"))).isNotEmpty();
  }

  @Test
  @Order(13)
  void deletingTheProjectPurgesItsCachedEmbeddings() throws Exception {
    assertThat(delete(project).statusCode()).isEqualTo(204);
    long chunks =
        jdbc.sql("SELECT count(*) FROM chunk WHERE project_id = :p")
            .param("p", project)
            .query(Long.class)
            .single();
    assertThat(chunks).isZero();
    long orphanVectors =
        jdbc.sql(
                "SELECT count(*) FROM embedding_cache e WHERE NOT EXISTS (SELECT 1 FROM chunk c WHERE c.content_sha256 = e.content_sha256)")
            .query(Long.class)
            .single();
    assertThat(orphanVectors).isZero();
  }
}
