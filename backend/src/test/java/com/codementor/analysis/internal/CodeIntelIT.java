package com.codementor.analysis.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.codementor.support.AbstractFixtureIT;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/** Code-intelligence API on the analyzed spring-petshop fixture (API_CONTRACTS.md §6.1; P4-13). */
class CodeIntelIT extends AbstractFixtureIT {

  static UUID project;
  static final String BASE = "spring-petshop/src/main/java/com/acme/petshop/";

  @BeforeEach
  void importOnce() throws Exception {
    if (project == null) project = importAndAwait(zipFixture("spring-petshop"));
  }

  private String api(String path) {
    return "/api/v1/projects/" + project + path;
  }

  private static String enc(String s) {
    return URLEncoder.encode(s, StandardCharsets.UTF_8);
  }

  private JsonNode symbolNamed(String qualifiedName) throws Exception {
    String simple = qualifiedName.replaceAll(".*[.#]", "").replaceAll("\\(.*", "");
    for (JsonNode s : getJson(api("/symbols?size=200&q=" + enc(simple))).path("items")) {
      if (s.path("qualifiedName").asString().equals(qualifiedName)) return s;
    }
    throw new AssertionError("no " + qualifiedName);
  }

  @Test
  void outlineIsANestedTree() throws Exception {
    JsonNode outline = getJson(api("/files/outline?path=" + enc(BASE + "service/PetService.java")));
    assertThat(outline).hasSize(1);
    JsonNode type = outline.get(0);
    assertThat(type.path("qualifiedName").asString())
        .isEqualTo("com.acme.petshop.service.PetService");
    assertThat(type.path("roles").toString()).contains("SPRING_SERVICE");
    assertThat(type.path("children").findValuesAsString("name"))
        .contains("pets", "owners", "PetService", "addPet", "petsOf");
  }

  @Test
  void symbolSearchFiltersByNameKindRoleAndPath() throws Exception {
    JsonNode services = getJson(api("/symbols?role=SPRING_SERVICE&kind=CLASS"));
    assertThat(services.path("items").findValuesAsString("name"))
        .containsExactlyInAnyOrder("OwnerService", "PetService", "VisitService");
    JsonNode byName = getJson(api("/symbols?q=petrepo"));
    assertThat(byName.path("items").get(0).path("name").asString()).isEqualTo("PetRepository");
    JsonNode inWeb = getJson(api("/symbols?kind=CLASS&path=" + enc(BASE + "web")));
    assertThat(inWeb.path("items").findValuesAsString("name"))
        .contains("OwnerController", "PetController")
        .doesNotContain("PetService");
    assertThat(get(api("/symbols?kind=BOGUS")).statusCode()).isEqualTo(400);
  }

  @Test
  void detailIncludesAnnotationsRoutesAndRelationCounts() throws Exception {
    JsonNode handler = symbolNamed("com.acme.petshop.web.PetController#add(Long,PetForm)");
    JsonNode detail = getJson(api("/symbols/" + handler.path("id").asString()));
    assertThat(detail.path("routes").get(0).path("path").asString())
        .isEqualTo("/api/owners/{ownerId}/pets");
    assertThat(detail.path("routes").get(0).path("httpMethod").asString()).isEqualTo("POST");
    assertThat(detail.path("annotations").findValuesAsString("name")).contains("PostMapping");
    assertThat(detail.path("parent").path("name").asString()).isEqualTo("PetController");
    assertThat(detail.path("relationCounts").path("CALLS:OUTGOING").asLong()).isEqualTo(2);
    assertThat(get(api("/symbols/" + UUID.randomUUID())).statusCode()).isEqualTo(404);
  }

  @Test
  void relationsCarryConfidenceAndFilterByDirectionKindAndConfidence() throws Exception {
    String id =
        symbolNamed("com.acme.petshop.service.PetService#addPet(Long,Pet)").path("id").asString();
    JsonNode all = getJson(api("/symbols/" + id + "/relations"));
    assertThat(all.findValuesAsString("confidence")).contains("NAME_MATCH", "UNRESOLVED");
    JsonNode incoming = getJson(api("/symbols/" + id + "/relations?direction=INCOMING"));
    assertThat(incoming)
        .allSatisfy(r -> assertThat(r.path("direction").asString()).isEqualTo("INCOMING"));
    assertThat(incoming.findValuesAsString("name")).contains("add"); // PetController#add calls it
    JsonNode confident =
        getJson(api("/symbols/" + id + "/relations?direction=OUTGOING&minConfidence=NAME_MATCH"));
    assertThat(confident.findValuesAsString("confidence"))
        .doesNotContain("UNRESOLVED", "AMBIGUOUS");
    JsonNode calls = getJson(api("/symbols/" + id + "/relations?direction=OUTGOING&kind=CALLS"));
    assertThat(calls.findValuesAsString("external"))
        .contains("com.acme.petshop.repository.PetRepository#save");

    String service = symbolNamed("com.acme.petshop.service.PetService").path("id").asString();
    JsonNode injected =
        getJson(api("/symbols/" + service + "/relations?direction=INCOMING&kind=INJECTS"));
    assertThat(injected.get(0).path("confidence").asString()).isEqualTo("EXACT");
    assertThat(get(api("/symbols/" + id + "/relations?minConfidence=SURE")).statusCode())
        .isEqualTo(400);
  }

  @Test
  void definitionJumpsFromAUsageToTheDeclaration() throws Exception {
    // PetController.java line 33: "return pets.addPet(ownerId, form.toPet());" — column of "addPet"
    JsonNode loc =
        getJson(
            api("/definition?path=" + enc(BASE + "web/PetController.java") + "&line=33&column=17"));
    assertThat(loc.path("path").asString()).isEqualTo(BASE + "service/PetService.java");
    assertThat(loc.path("startLine").asInt()).isEqualTo(23);
    // a JDK call has no project definition
    assertThat(
            get(api(
                    "/definition?path="
                        + enc(BASE + "service/OwnerService.java")
                        + "&line=19&column=38"))
                .statusCode())
        .isEqualTo(404);
    assertThat(get(api("/definition?path=" + enc("../../etc/passwd") + "&line=1")).statusCode())
        .isEqualTo(400);
  }
}
