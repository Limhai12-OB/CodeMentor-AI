package com.codementor;

import static org.assertj.core.api.Assertions.assertThat;

import com.codementor.support.AbstractIntegrationTest;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * Keeps {@code backend/openapi.json} (the contract snapshot used to generate frontend types) in
 * sync with the running API (P1-09). After an intentional API change run {@code ./mvnw verify
 * -Dopenapi.update=true} and commit the updated snapshot.
 */
class OpenApiSnapshotIT extends AbstractIntegrationTest {

  private static final Path SNAPSHOT = Path.of("openapi.json");

  @Autowired JsonMapper json;

  @Test
  void openApiDocumentMatchesCommittedSnapshot() throws Exception {
    String live = get("/api/v1/openapi.json").body();
    Map<String, Object> doc = json.readValue(live, Map.class);
    doc.remove("servers"); // contains the random test port
    JsonMapper canonical =
        json.rebuild()
            .enable(SerializationFeature.INDENT_OUTPUT)
            .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
            .build();
    String normalized = canonical.writeValueAsString(doc) + "\n";

    if (Boolean.getBoolean("openapi.update") || !Files.exists(SNAPSHOT)) {
      Files.writeString(SNAPSHOT, normalized);
    }
    assertThat(Files.readString(SNAPSHOT))
        .as("OpenAPI drift: run ./mvnw verify -Dopenapi.update=true and commit openapi.json")
        .isEqualTo(normalized);
  }
}
