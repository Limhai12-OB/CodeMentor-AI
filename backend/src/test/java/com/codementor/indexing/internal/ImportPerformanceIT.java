package com.codementor.indexing.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.codementor.support.AbstractFixtureIT;
import com.codementor.support.RetrievalEvaluation;
import com.codementor.support.ZipFixtures;
import java.lang.management.ManagementFactory;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.JsonNode;

/**
 * NFR-001 / NFR-002 benchmark on generated Java projects (TESTING_STRATEGY.md §11; P4-26). Skipped
 * unless run with {@code -Pperf}. Embeddings are excluded (NFR-001): Ollama is unreachable in
 * tests, so the background REINDEX job fails fast after the import has finished. Results go to
 * {@code target/perf/import.md} and are copied into {@code docs/PERFORMANCE.md} by hand.
 */
@EnabledIfSystemProperty(named = "perf", matches = "true")
class ImportPerformanceIT extends AbstractFixtureIT {

  @Autowired JdbcClient jdbc;

  /**
   * A layered Spring project: per domain an entity, repository, service and controller, plus plain
   * helper classes, so files have realistic imports, injection and cross-file calls.
   */
  static byte[] generatedProject(String name, int files) throws Exception {
    ZipFixtures zip = ZipFixtures.zip();
    zip.file(
        name + "/pom.xml",
        """
        <project><modelVersion>4.0.0</modelVersion>
          <parent><groupId>org.springframework.boot</groupId><artifactId>spring-boot-starter-parent</artifactId><version>3.4.1</version></parent>
          <artifactId>%s</artifactId><properties><java.version>21</java.version></properties>
          <dependencies><dependency><groupId>org.springframework.boot</groupId><artifactId>spring-boot-starter-web</artifactId></dependency>
          <dependency><groupId>org.springframework.boot</groupId><artifactId>spring-boot-starter-data-jpa</artifactId></dependency></dependencies>
        </project>
        """
            .formatted(name));
    String root = "com." + name.replace("-", ""); // unique per project: no analysis-cache hits
    String base = name + "/src/main/java/" + root.replace('.', '/') + "/";
    zip.file(
        base + "App.java",
        "package com.gen;\n@org.springframework.boot.autoconfigure.SpringBootApplication\npublic class App {\n"
            + "  public static void main(String[] args) { org.springframework.boot.SpringApplication.run(App.class, args); }\n}\n");
    int written = 2;
    int domain = 0;
    while (written < files) {
      String d = "d" + domain;
      String E = "Item" + domain;
      String pkg = root + "." + d;
      String dir = base + d + "/";
      String prev =
          domain > 0 ? root + ".d" + (domain - 1) + ".Item" + (domain - 1) + "Service" : null;
      zip.file(
          dir + E + ".java",
          "package "
              + pkg
              + ";\n\nimport jakarta.persistence.*;\n\n/** Entity "
              + E
              + ". */\n@Entity\npublic class "
              + E
              + " {\n  @Id @GeneratedValue private Long id;\n  private String name;\n  private int quantity;\n\n"
              + "  public Long getId() { return id; }\n  public String getName() { return name; }\n  public void setName(String name) { this.name = name; }\n"
              + "  public int getQuantity() { return quantity; }\n  public void setQuantity(int quantity) {\n    if (quantity < 0) {\n      throw new IllegalArgumentException(\"negative\");\n    }\n    this.quantity = quantity;\n  }\n}\n");
      zip.file(
          dir + E + "Repository.java",
          "package "
              + pkg
              + ";\n\nimport java.util.List;\nimport org.springframework.data.jpa.repository.JpaRepository;\n\npublic interface "
              + E
              + "Repository extends JpaRepository<"
              + E
              + ", Long> {\n  List<"
              + E
              + "> findByNameContaining(String name);\n}\n");
      zip.file(
          dir + E + "Service.java",
          "package "
              + pkg
              + ";\n\nimport java.util.List;\nimport org.springframework.stereotype.Service;\nimport org.springframework.transaction.annotation.Transactional;\n"
              + (prev != null ? "import " + prev + ";\n" : "")
              + "\n/** Business rules for "
              + E
              + ". */\n@Service\npublic class "
              + E
              + "Service {\n  private final "
              + E
              + "Repository repository;\n"
              + (prev != null
                  ? "  private final " + prev.substring(prev.lastIndexOf('.') + 1) + " upstream;\n"
                  : "")
              + "\n  public "
              + E
              + "Service("
              + E
              + "Repository repository"
              + (prev != null ? ", " + prev.substring(prev.lastIndexOf('.') + 1) + " upstream" : "")
              + ") {\n    this.repository = repository;\n"
              + (prev != null ? "    this.upstream = upstream;\n" : "")
              + "  }\n\n"
              + "  public List<"
              + E
              + "> search(String name) {\n    if (name == null || name.isBlank()) {\n      return repository.findAll();\n    }\n    return repository.findByNameContaining(name);\n  }\n\n"
              + "  @Transactional\n  public "
              + E
              + " restock(Long id, int amount) {\n    "
              + E
              + " item = repository.findById(id).orElseThrow();\n"
              + "    item.setQuantity(item.getQuantity() + amount);\n"
              + (prev != null ? "    upstream.search(item.getName());\n" : "")
              + "    return repository.save(item);\n  }\n}\n");
      zip.file(
          dir + E + "Controller.java",
          "package "
              + pkg
              + ";\n\nimport java.util.List;\nimport org.springframework.web.bind.annotation.*;\n\n@RestController\n@RequestMapping(\"/api/"
              + d
              + "\")\npublic class "
              + E
              + "Controller {\n  private final "
              + E
              + "Service service;\n\n  public "
              + E
              + "Controller("
              + E
              + "Service service) {\n    this.service = service;\n  }\n\n"
              + "  @GetMapping\n  public List<"
              + E
              + "> list(@RequestParam(required = false) String name) {\n    return service.search(name);\n  }\n\n"
              + "  @PostMapping(\"/{id}/restock\")\n  public "
              + E
              + " restock(@PathVariable Long id, @RequestParam int amount) {\n    return service.restock(id, amount);\n  }\n}\n");
      written += 4;
      for (int h = 0; h < 4 && written < files; h++, written++) {
        String H = E + "Helper" + h;
        StringBuilder body = new StringBuilder();
        for (int m = 0; m < 6; m++) {
          body.append("  /** Computes value ")
              .append(m)
              .append(". */\n  public int value")
              .append(m)
              .append("(int input) {\n    int total = 0;\n")
              .append("    for (int i = 0; i < input; i++) {\n      total += i % ")
              .append(m + 2)
              .append(" == 0 ? i : -1;\n    }\n")
              .append("    return total;\n  }\n\n");
        }
        zip.file(
            dir + "util/" + H + ".java",
            "package "
                + pkg
                + ".util;\n\nimport "
                + pkg
                + "."
                + E
                + ";\n\npublic class "
                + H
                + " {\n"
                + body
                + "  public String describe("
                + E
                + " item) {\n    return item.getName() + \":\" + value0(item.getQuantity());\n  }\n}\n");
      }
      domain++;
    }
    zip.file(name + "/README.md", "# " + name + "\n\nGenerated benchmark project.\n");
    return zip.bytes();
  }

  record Run(
      String name,
      int files,
      double totalSeconds,
      Map<String, Object> stageMs,
      int symbols,
      int relations,
      int chunks,
      double treeP95,
      double contentP95,
      double keywordP95,
      long heapMb) {}

  @Test
  void importAndAnalysisMeetNfr001() throws Exception {
    List<Run> runs = new ArrayList<>();
    for (int files : new int[] {1000, 2000}) runs.add(measure("gen-" + files, files));
    StringBuilder report =
        new StringBuilder("## Import benchmark (generated Java projects)\n\n")
            .append(
                String.format(
                    Locale.ROOT,
                    "Run %s · %s %s · %d cores · max heap %d MB · Java %s%n%n",
                    Instant.now(),
                    System.getProperty("os.name"),
                    System.getProperty("os.arch"),
                    Runtime.getRuntime().availableProcessors(),
                    Runtime.getRuntime().maxMemory() / (1024 * 1024),
                    System.getProperty("java.version")))
            .append(
                "| Project | Files | Import → READY (s) | Extract | Scan | Analyze | Index | Symbols | Relations | Chunks | Tree p95 (ms) | Content p95 (ms) | Keyword search p95 (ms) | Heap after (MB) |\n")
            .append("|---|---|---|---|---|---|---|---|---|---|---|---|---|---|\n");
    for (Run r : runs) {
      report.append(
          String.format(
              Locale.ROOT,
              "| %s | %d | %.1f | %s | %s | %s | %s | %d | %d | %d | %.0f | %.0f | %.0f | %d |%n",
              r.name(),
              r.files(),
              r.totalSeconds(),
              ms(r.stageMs(), "EXTRACTING"),
              ms(r.stageMs(), "SCANNING"),
              ms(r.stageMs(), "ANALYZING"),
              ms(r.stageMs(), "INDEXING"),
              r.symbols(),
              r.relations(),
              r.chunks(),
              r.treeP95(),
              r.contentP95(),
              r.keywordP95(),
              r.heapMb()));
    }
    RetrievalEvaluation.write(Path.of("target/perf/import.md"), report.toString());
    System.out.println(report);
    Run medium = runs.get(0);
    Run large = runs.get(1);
    assertThat(medium.totalSeconds())
        .as("NFR-001: 1 000 files import + analysis ≤ 2 min")
        .isLessThanOrEqualTo(120);
    assertThat(((Number) large.stageMs().get("ANALYZING")).doubleValue() / 1000)
        .as("NFR-001: 2 000-file analysis stage ≤ 60 s")
        .isLessThanOrEqualTo(60);
    assertThat(medium.treeP95()).as("NFR-002 tree p95").isLessThanOrEqualTo(300);
    assertThat(medium.contentP95()).as("NFR-002 content p95").isLessThanOrEqualTo(300);
    assertThat(medium.keywordP95()).as("NFR-002 keyword search p95").isLessThanOrEqualTo(500);
  }

  private Run measure(String name, int files) throws Exception {
    byte[] archive = generatedProject(name, files);
    long start = System.nanoTime();
    UUID project = importAndAwait(archive);
    double total = (System.nanoTime() - start) / 1e9;
    String jobId =
        jdbc.sql("SELECT id::text FROM job WHERE project_id = :p AND type = 'IMPORT_PIPELINE'")
            .param("p", project)
            .query(String.class)
            .single();
    JsonNode timings =
        json.readTree(
            jdbc.sql("SELECT stage_timings::text FROM job WHERE id = CAST(:j AS uuid)")
                .param("j", jobId)
                .query(String.class)
                .single());
    Map<String, Object> stageMs = new java.util.LinkedHashMap<>();
    timings.properties().forEach(e -> stageMs.put(e.getKey(), e.getValue().asLong()));
    int symbols = count("SELECT count(*) FROM symbol WHERE project_id = :p", project);
    int relations = count("SELECT count(*) FROM symbol_relation WHERE project_id = :p", project);
    int chunks = count("SELECT count(*) FROM chunk WHERE project_id = :p", project);

    String api = "/api/v1/projects/" + project;
    String javaRoot = name + "/src/main/java/com/" + name.replace("-", "");
    String svc = javaRoot + "/d7/Item7Service.java";
    double tree =
        p95(() ->
            get(api + "/files/tree?path=" + enc(javaRoot) + "&depth=1&offset=0").statusCode());
    double content = p95(() -> get(api + "/files/content?path=" + enc(svc)).statusCode());
    double keyword =
        p95(() ->
            send(
                    "POST",
                    api + "/search",
                    "{\"query\":\"restock item quantity\",\"mode\":\"KEYWORD\"}",
                    Map.of())
                .statusCode());
    System.gc();
    long heap = ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed() / (1024 * 1024);
    return new Run(
        name, files, total, stageMs, symbols, relations, chunks, tree, content, keyword, heap);
  }

  private int count(String sql, UUID project) {
    return jdbc.sql(sql).param("p", project).query(Integer.class).single();
  }

  interface Call {
    int status() throws Exception;
  }

  /** p95 over 40 requests after 5 warm-up requests (milliseconds). */
  private static double p95(Call call) throws Exception {
    for (int i = 0; i < 5; i++) assertThat(call.status()).isEqualTo(200);
    List<Double> times = new ArrayList<>();
    for (int i = 0; i < 40; i++) {
      long t = System.nanoTime();
      assertThat(call.status()).isEqualTo(200);
      times.add((System.nanoTime() - t) / 1e6);
    }
    Collections.sort(times);
    return times.get((int) Math.ceil(0.95 * times.size()) - 1);
  }

  private static String ms(Map<String, Object> stageMs, String stage) {
    Object v = stageMs.get(stage);
    return v == null
        ? "–"
        : String.format(Locale.ROOT, "%.1f s", ((Number) v).doubleValue() / 1000);
  }

  private static String enc(String s) {
    return URLEncoder.encode(s, StandardCharsets.UTF_8);
  }
}
