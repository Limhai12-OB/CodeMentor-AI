package com.codementor.analysis.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.codementor.support.AbstractFixtureIT;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/** Overview facts on the analyzed spring-petshop fixture (API_CONTRACTS.md §4; P4-24, AC-OV-01). */
class OverviewIT extends AbstractFixtureIT {

  static UUID project;

  @BeforeEach
  void importOnce() throws Exception {
    if (project == null) project = importAndAwait(zipFixture("spring-petshop"));
  }

  private JsonNode facts(String path) throws Exception {
    return getJson("/api/v1/projects/" + project + path);
  }

  private static List<String> texts(JsonNode array, String field) {
    List<String> out = new ArrayList<>();
    array.forEach(n -> out.add(n.path(field).asString()));
    return out;
  }

  @Test
  void technologiesComeWithVersionsAndEvidenceLines() throws Exception {
    JsonNode techs = facts("/technologies");
    assertThat(texts(techs, "name"))
        .startsWith("Java") // languages first
        .contains("Spring Boot", "Spring Data JPA", "Maven", "JUnit", "H2 Database");
    JsonNode boot = null;
    for (JsonNode t : techs) if (t.path("name").asString().equals("Spring Boot")) boot = t;
    assertThat(boot.path("version").asString()).isEqualTo("3.4.1");
    assertThat(boot.path("category").asString()).isEqualTo("FRAMEWORK");
    assertThat(boot.path("evidence").get(0).path("path").asString())
        .isEqualTo("spring-petshop/pom.xml");
    assertThat(boot.path("evidence").get(0).path("line").asInt()).isEqualTo(6);
  }

  @Test
  void structureListsTopLevelFoldersBelowTheWrapper() throws Exception {
    JsonNode structure = facts("/structure");
    assertThat(texts(structure, "path"))
        .containsExactly(
            "spring-petshop/src", "spring-petshop/README.md", "spring-petshop/pom.xml");
    JsonNode src = structure.get(0);
    assertThat(src.path("directory").asBoolean()).isTrue();
    assertThat(src.path("role").asString()).isEqualTo("SOURCE");
    assertThat(src.path("files").asInt()).isEqualTo(23);
    assertThat(texts(src.path("languages"), "")).isNotNull();
    assertThat(src.path("languages").get(0).asString()).isEqualTo("java");
  }

  @Test
  void moduleGraphHasLayersEdgesAndFiles() throws Exception {
    JsonNode graph = facts("/modules");
    assertThat(texts(graph.path("nodes"), "key"))
        .contains("com.acme.petshop.web", "com.acme.petshop.service", "com.acme.petshop.model");
    JsonNode service = null;
    for (JsonNode n : graph.path("nodes"))
      if (n.path("key").asString().equals("com.acme.petshop.service")) service = n;
    assertThat(service.path("layer").asString()).isEqualTo("SERVICE");
    assertThat(service.path("fileCount").asInt()).isEqualTo(4);
    assertThat(graph.path("edges").size()).isEqualTo(7);
    assertThat(graph.path("edges").get(0).path("weight").asInt())
        .isEqualTo(13); // web → service, heaviest first

    JsonNode files = facts("/modules/" + service.path("id").asString() + "/files");
    assertThat(texts(files, "path"))
        .allSatisfy(p -> assertThat(p).contains("/service/"))
        .hasSize(4);
    assertThat(getStatus("/modules/" + UUID.randomUUID() + "/files")).isEqualTo(404);
  }

  @Test
  void entryPointsRoutesDependenciesAndComplexity() throws Exception {
    assertThat(texts(facts("/entry-points"), "kind"))
        .containsExactly("SPRING_BOOT_APP", "MAIN_METHOD");
    JsonNode routes = facts("/routes");
    assertThat(routes.size()).isEqualTo(7);
    assertThat(routes.get(0).path("path").asString()).isEqualTo("/api/owners");
    assertThat(routes.get(0).path("handler").path("qualifiedName").asString())
        .startsWith("com.acme.petshop.web.OwnerController#");

    JsonNode deps = facts("/dependencies");
    assertThat(texts(deps, "name")).contains("org.springframework.boot:spring-boot-starter-web");
    assertThat(deps.get(0).path("manifestPath").asString()).isEqualTo("spring-petshop/pom.xml");

    JsonNode complexity = facts("/complexity?limit=3");
    assertThat(complexity.path("largestFiles").size()).isEqualTo(3);
    assertThat(complexity.path("largestFiles").get(0).path("path").asString()).endsWith("Pet.java");
    assertThat(complexity.path("longestMethods").size()).isEqualTo(3);
    assertThat(complexity.path("highestFanIn").get(0).path("symbol").path("name").asString())
        .isIn("Pet", "Owner");
    assertThat(getStatus("/complexity?limit=50")).isEqualTo(400);
  }

  @Test
  void diagnosticsAreFilterableAndPaged() throws Exception {
    JsonNode all = facts("/diagnostics");
    assertThat(all.path("totalItems").asLong()).isEqualTo(1);
    JsonNode d = all.path("items").get(0);
    assertThat(d.path("code").asString()).isEqualTo("PARSE_ERROR");
    assertThat(d.path("path").asString()).endsWith("legacy/Broken.java");
    assertThat(facts("/diagnostics?severity=ERROR").path("totalItems").asLong()).isZero();
    assertThat(getStatus("/diagnostics?stage=PARSING")).isEqualTo(400);
  }

  @Test
  void overviewAggregatesThePanelsInOneCall() throws Exception {
    JsonNode o = facts("/overview");
    assertThat(o.path("technologies").size()).isEqualTo(8);
    assertThat(o.path("routesCount").asInt()).isEqualTo(7);
    assertThat(o.path("entryPoints").size()).isEqualTo(2);
    assertThat(o.path("modules").path("nodes").size()).isEqualTo(8);
    assertThat(o.path("keyComponents").get(0).path("value").asInt()).isPositive();
    assertThat(o.path("status").path("analysis").path("state").asString()).isEqualTo("DONE");
    assertThat(o.path("status").path("projectStatus").asString()).isEqualTo("READY");
    assertThat(getStatus("/../" + UUID.randomUUID() + "/overview")).isIn(400, 404);
    assertThat(get("/api/v1/projects/" + UUID.randomUUID() + "/overview").statusCode())
        .isEqualTo(404);
  }

  @Test
  void keyComponentsIncludeJsFunctionsAndComponents() throws Exception {
    UUID blog = importFixture("next-blog");
    JsonNode o = getJson("/api/v1/projects/" + blog + "/overview");
    List<String> names = new ArrayList<>();
    o.path("keyComponents")
        .forEach(k ->
            names.add(k.path("symbol").path("name").asString() + ":" + k.path("value").asInt()));
    assertThat(names).contains("formatDate:2", "getPosts:2");
    assertThat(o.path("routesCount").asInt()).isEqualTo(4);
  }

  private int getStatus(String path) throws Exception {
    return get("/api/v1/projects/" + project + path).statusCode();
  }
}
