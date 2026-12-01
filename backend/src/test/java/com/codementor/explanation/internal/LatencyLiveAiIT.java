package com.codementor.explanation.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.codementor.analysis.CodeFacts;
import com.codementor.support.AbstractFixtureIT;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.JsonNode;

/**
 * P10-02 performance with the real local Ollama: NFR-003 time to the first streamed token (cold,
 * after unloading the model, and warm), and NFR-073 index storage against source size with real
 * embeddings. Run: {@code ./mvnw verify -Plive-ai -Dit.test=LatencyLiveAiIT}. Report:
 * target/perf/latency.md.
 */
@EnabledIfSystemProperty(named = "live-ai", matches = "true")
class LatencyLiveAiIT extends AbstractFixtureIT {

  static final String URL = System.getProperty("ollama.url", "http://localhost:11434");
  static final int WARM_RUNS = 5;

  @Autowired CodeFacts code;
  @Autowired JdbcClient jdbc;

  record Timing(long firstEventMs, long firstTokenMs, long totalMs, boolean loadingAnnounced) {}

  @Test
  void firstTokenAndIndexStorage() throws Exception {
    assertThat(
            send("PUT", "/api/v1/ai/connection", "{\"baseUrl\":\"" + URL + "\"}", Map.of())
                .statusCode())
        .isEqualTo(200);
    UUID project = importFixture("spring-petshop");
    awaitEmbedded(project);
    UUID addPet =
        code.symbols(project).stream()
            .filter(s -> s.qualifiedName().contains("PetService#addPet("))
            .findFirst()
            .orElseThrow()
            .id();
    String explain =
        "{\"target\":{\"type\":\"SYMBOL\",\"symbolId\":\""
            + addPet
            + "\"},\"depth\":\"INTERMEDIATE\",\"regenerate\":true}";
    String explainModel = routedModel("EXPLANATION");
    String chatModel = routedModel("TUTOR_CHAT");

    StringBuilder md = new StringBuilder("# NFR-003 time to first token (live)\n\n");
    md.append("Ollama at ")
        .append(URL)
        .append(". Explanation model: ")
        .append(explainModel)
        .append("; tutor model: ")
        .append(chatModel)
        .append(".\n\n");
    md.append(
        "| Task | Run | First event (ms) | First token (ms) | Total (ms) | Loading notice |\n|---|---|---|---|---|---|\n");

    List<Long> warmExplain = new ArrayList<>();
    unloadAll();
    Timing cold = stream("/api/v1/projects/" + project + "/explanations", explain);
    row(md, "Explanation", "cold", cold);
    for (int i = 0; i < WARM_RUNS; i++) {
      Timing t = stream("/api/v1/projects/" + project + "/explanations", explain);
      warmExplain.add(t.firstTokenMs());
      row(md, "Explanation", "warm " + (i + 1), t);
    }

    List<Long> warmChat = new ArrayList<>();
    unloadAll();
    send("DELETE", "/api/v1/projects/" + project + "/chat/messages?confirm=true", "", Map.of());
    Timing coldChat =
        stream(
            "/api/v1/projects/" + project + "/chat/messages",
            "{\"content\":\"What does PetService.addPet do?\"}");
    row(md, "Tutor chat", "cold", coldChat);
    for (int i = 0; i < WARM_RUNS; i++) {
      send("DELETE", "/api/v1/projects/" + project + "/chat/messages?confirm=true", "", Map.of());
      Timing t =
          stream(
              "/api/v1/projects/" + project + "/chat/messages",
              "{\"content\":\"How does PetService save a pet?\"}");
      warmChat.add(t.firstTokenMs());
      row(md, "Tutor chat", "warm " + (i + 1), t);
    }

    md.append("\n| Requirement | Target | Measured |\n|---|---|---|\n")
        .append("| NFR-003 warm, explanation (median of ")
        .append(WARM_RUNS)
        .append(") | ≤ 5 s | ")
        .append(median(warmExplain))
        .append(" ms |\n")
        .append("| NFR-003 warm, tutor chat (median) | ≤ 5 s | ")
        .append(median(warmChat))
        .append(" ms |\n")
        .append("| NFR-003 cold, explanation | ≤ 30 s | ")
        .append(cold.firstTokenMs())
        .append(" ms |\n")
        .append("| NFR-003 cold, tutor chat | ≤ 30 s | ")
        .append(coldChat.firstTokenMs())
        .append(" ms |\n");

    // NFR-073: index storage (chunks, full-text, vectors) against the source size.
    long source =
        jdbc.sql(
                "SELECT coalesce(sum(size_bytes), 0) FROM project_file WHERE project_id = :p AND kind = 'FILE'")
            .param("p", project)
            .query(Long.class)
            .single();
    long chunks =
        jdbc.sql("SELECT coalesce(sum(pg_column_size(c.*)), 0) FROM chunk c WHERE project_id = :p")
            .param("p", project)
            .query(Long.class)
            .single();
    long vectors =
        jdbc.sql(
                "SELECT coalesce(sum(pg_column_size(e.*)), 0) FROM chunk_embedding e JOIN chunk c ON c.id = e.chunk_id WHERE c.project_id = :p")
            .param("p", project)
            .query(Long.class)
            .single();
    md.append(
            "| NFR-073 index storage / source (rows only, excluding shared index pages) | ≤ 3× | ")
        .append(
            String.format(
                "%.2f× (source %d B, chunks %d B, vectors %d B)",
                (chunks + vectors) / (double) Math.max(1, source), source, chunks, vectors))
        .append(" |\n");

    Path out = Path.of("target", "perf", "latency.md");
    Files.createDirectories(out.getParent());
    Files.writeString(out, md.toString());
    assertThat(cold.firstTokenMs()).isPositive();
  }

  private String routedModel(String task) throws Exception {
    for (JsonNode r : getJson("/api/v1/ai/routing").path("routes"))
      if (r.path("taskType").asString().equals(task)) return r.path("model").asString();
    return "?";
  }

  private void awaitEmbedded(UUID project) throws Exception {
    long deadline = System.currentTimeMillis() + Duration.ofMinutes(5).toMillis();
    while (System.currentTimeMillis() < deadline) {
      JsonNode s = getJson("/api/v1/projects/" + project + "/analysis/status");
      JsonNode index = s.path("index");
      if (index.path("chunksTotal").asLong() > 0
          && index.path("chunksEmbedded").asLong() == index.path("chunksTotal").asLong()
          && s.path("activeJob").isNull()) return;
      Thread.sleep(500);
    }
    throw new AssertionError("embeddings didn't finish");
  }

  /** Unloads every model Ollama has in memory (keep_alive 0), so the next call is a cold start. */
  private void unloadAll() throws Exception {
    HttpClient c = HttpClient.newHttpClient();
    JsonNode ps =
        json.readTree(
            c.send(
                    HttpRequest.newBuilder(URI.create(URL + "/api/ps")).build(),
                    HttpResponse.BodyHandlers.ofString())
                .body());
    for (JsonNode m : ps.path("models")) {
      String body = "{\"model\":" + jsonString(m.path("name").asString()) + ",\"keep_alive\":0}";
      c.send(
          HttpRequest.newBuilder(URI.create(URL + "/api/generate"))
              .POST(HttpRequest.BodyPublishers.ofString(body))
              .build(),
          HttpResponse.BodyHandlers.ofString());
    }
    Thread.sleep(1000);
  }

  private Timing stream(String path, String body) throws Exception {
    long start = System.nanoTime();
    HttpResponse<Stream<String>> r =
        http.send(
            HttpRequest.newBuilder(url(path))
                .header("Content-Type", "application/json")
                .header("Accept", "text/event-stream")
                .header("X-CodeMentor-Client", "web")
                .timeout(Duration.ofMinutes(5))
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build(),
            HttpResponse.BodyHandlers.ofLines());
    long firstEvent = -1;
    long firstToken = -1;
    boolean loading = false;
    try (Stream<String> lines = r.body()) {
      Iterator<String> it = lines.iterator();
      while (it.hasNext()) {
        String line = it.next();
        long now = (System.nanoTime() - start) / 1_000_000;
        if (line.startsWith("event:")) {
          String name = line.substring(6).strip();
          if (firstEvent < 0) firstEvent = now;
          if (name.equals("loading")) loading = true;
          if (name.equals("delta") && firstToken < 0) firstToken = now;
          if (name.equals("done") || name.equals("error")) break;
        }
      }
    }
    return new Timing(firstEvent, firstToken, (System.nanoTime() - start) / 1_000_000, loading);
  }

  private static void row(StringBuilder md, String task, String run, Timing t) {
    md.append("| ")
        .append(task)
        .append(" | ")
        .append(run)
        .append(" | ")
        .append(t.firstEventMs())
        .append(" | ")
        .append(t.firstTokenMs())
        .append(" | ")
        .append(t.totalMs())
        .append(" | ")
        .append(t.loadingAnnounced() ? "yes" : "no")
        .append(" |\n");
  }

  private static long median(List<Long> values) {
    List<Long> sorted = values.stream().sorted().toList();
    return sorted.get(sorted.size() / 2);
  }
}
