package com.codementor.support;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Test-only HTTP fake of the documented Ollama endpoints we call (/api/version, tags, show, ps,
 * generate, embed, chat). Responses follow the shapes in docs.ollama.com/api and the real responses
 * recorded from Ollama 0.40.11 on 2026-11-29 (MODEL_ROUTING.md §7). Behaviour that the docs leave
 * open (error bodies, disconnects) is verified separately against a real Ollama in {@code
 * OllamaLiveAiIT}.
 *
 * <p>Never used by production code: product features always talk to a real Ollama.
 */
public final class FakeOllama implements AutoCloseable {

  /**
   * A scripted chat answer: NDJSON lines written with an optional delay between them, and an
   * optional delay before the response starts (a cold model load).
   */
  public record ChatScript(
      List<String> lines, long delayMs, int status, String errorBody, long loadMs) {
    public ChatScript(List<String> lines, long delayMs, int status, String errorBody) {
      this(lines, delayMs, status, errorBody, 0);
    }

    public static ChatScript ok(String thinking, String content) {
      List<String> lines = new ArrayList<>();
      if (thinking != null) {
        for (String part : split(thinking)) {
          lines.add(chunk("\"thinking\":" + quote(part)));
        }
      }
      for (String part : split(content)) {
        lines.add(chunk("\"content\":" + quote(part)));
      }
      lines.add(
          "{\"model\":\"m\",\"message\":{\"role\":\"assistant\",\"content\":\"\"},\"done\":true,"
              + "\"done_reason\":\"stop\",\"total_duration\":900000000,\"load_duration\":100000000,"
              + "\"prompt_eval_count\":42,\"prompt_eval_duration\":200000000,\"eval_count\":10,"
              + "\"eval_duration\":500000000}");
      return new ChatScript(lines, 0, 200, null, 0);
    }

    public static ChatScript httpError(int status, String body) {
      return new ChatScript(List.of(), 0, status, body, 0);
    }

    public ChatScript slow(long delayMs) {
      return new ChatScript(lines, delayMs, status, errorBody, loadMs);
    }

    /** Waits this long before sending any response, like Ollama loading a model. */
    public ChatScript coldLoad(long loadMs) {
      return new ChatScript(lines, delayMs, status, errorBody, loadMs);
    }

    private static String chunk(String field) {
      return "{\"model\":\"m\",\"message\":{\"role\":\"assistant\"," + field + "},\"done\":false}";
    }

    private static List<String> split(String s) {
      List<String> parts = new ArrayList<>();
      for (int i = 0; i < s.length(); i += 4) {
        parts.add(s.substring(i, Math.min(s.length(), i + 4)));
      }
      return parts;
    }
  }

  /** An installed model as /api/tags + /api/show report it. */
  public record Model(
      String name,
      String digest,
      long size,
      String family,
      List<String> capabilities,
      List<Object> thinkingValues,
      Map<String, Object> modelInfo) {}

  private static final JsonMapper JSON = JsonMapper.builder().build();

  private final HttpServer server;
  private final Map<String, Model> models = new ConcurrentHashMap<>();
  private final List<String> loaded = new CopyOnWriteArrayList<>();
  private final List<JsonNode> requests = new CopyOnWriteArrayList<>();
  private final List<ChatScript> chatQueue = Collections.synchronizedList(new ArrayList<>());
  private volatile ChatScript defaultChat = ChatScript.ok(null, "OK");
  private volatile int embeddingDim = 1024;
  private volatile boolean down;

  public FakeOllama() {
    try {
      server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    } catch (IOException e) {
      throw new IllegalStateException(e);
    }
    server.setExecutor(Executors.newCachedThreadPool());
    server.createContext("/", this::handle);
    server.start();
    resetModels();
  }

  public String url() {
    return "http://127.0.0.1:" + server.getAddress().getPort();
  }

  /** The five models installed on the development machine (MODEL_ROUTING.md §1). */
  public void resetModels() {
    models.clear();
    loaded.clear();
    chatQueue.clear();
    requests.clear();
    defaultChat = ChatScript.ok(null, "OK");
    embeddingDim = 1024;
    down = false;
    add(llm("qwen3:4b", "qwen3", 2_497_293_918L, List.of(true), 36, 8, 128, 40960));
    add(llm("qwen2.5:7b", "qwen2", 4_683_087_332L, null, 28, 4, 128, 32768));
    add(llm("gemma3:4b", "gemma3", 3_338_801_804L, null, 34, 4, 256, 131072));
    add(llm("llama3.2:3b", "llama", 2_019_393_189L, null, 28, 8, 128, 131072));
    add(
        new Model(
            "bge-m3:latest",
            "sha256:bge",
            1_157_672_605L,
            "bert",
            List.of("embedding"),
            null,
            Map.of(
                "general.architecture", "bert",
                "bert.embedding_length", 1024,
                "bert.context_length", 8192)));
  }

  public static Model llm(
      String name,
      String arch,
      long size,
      List<Object> thinkingValues,
      int blocks,
      int kvHeads,
      int keyLength,
      int ctx) {
    List<String> caps = new ArrayList<>(List.of("completion", "tools"));
    if (thinkingValues != null) {
      caps.add("thinking");
    }
    Map<String, Object> info = new LinkedHashMap<>();
    info.put("general.architecture", arch);
    info.put(arch + ".block_count", blocks);
    info.put(arch + ".attention.head_count_kv", kvHeads);
    info.put(arch + ".attention.key_length", keyLength);
    info.put(arch + ".context_length", ctx);
    info.put(arch + ".embedding_length", 2560);
    return new Model(name, "sha256:" + name.hashCode(), size, arch, caps, thinkingValues, info);
  }

  public void add(Model model) {
    models.put(model.name(), model);
  }

  public void remove(String name) {
    models.remove(name);
  }

  public void markLoaded(String name) {
    if (!loaded.contains(name)) {
      loaded.add(name);
    }
  }

  /** Simulates Ollama with nothing in memory (the next generation is a cold start). */
  public void unloadAll() {
    loaded.clear();
  }

  public List<String> loaded() {
    return List.copyOf(loaded);
  }

  public void setDown(boolean down) {
    this.down = down;
  }

  public void setEmbeddingDim(int dim) {
    this.embeddingDim = dim;
  }

  public void setDefaultChat(ChatScript script) {
    this.defaultChat = script;
  }

  /** Queues answers for the next chat calls (FIFO); falls back to the default afterwards. */
  public void enqueueChat(ChatScript... scripts) {
    chatQueue.addAll(List.of(scripts));
  }

  /** Request bodies received, newest last. */
  public List<JsonNode> requests(String path) {
    return requests.stream().filter(r -> r.path("_path").asString().equals(path)).toList();
  }

  @Override
  public void close() {
    server.stop(0);
  }

  // ------------------------------------------------------------------------------------------

  private void handle(HttpExchange ex) throws IOException {
    try (ex) {
      if (down) {
        // Simulates a stopped server as closely as HttpServer allows: reset without a response.
        ex.close();
        return;
      }
      String path = ex.getRequestURI().getPath();
      String raw = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
      JsonNode body = raw.isBlank() ? JSON.createObjectNode() : JSON.readTree(raw);
      var recorded = JSON.createObjectNode().put("_path", path);
      recorded.setAll((tools.jackson.databind.node.ObjectNode) body);
      requests.add(recorded);
      switch (path) {
        case "/api/version" -> json(ex, 200, Map.of("version", "0.40.11"));
        case "/api/tags" -> json(ex, 200, Map.of("models", tags()));
        case "/api/show" -> show(ex, body.path("model").asString());
        case "/api/ps" -> json(ex, 200, Map.of("models", ps()));
        case "/api/generate" -> generate(ex, body);
        case "/api/embed" -> embed(ex, body);
        case "/api/chat" -> chat(ex, body);
        default -> json(ex, 404, Map.of("error", "404 page not found"));
      }
    }
  }

  private List<Map<String, Object>> tags() {
    return models.values().stream()
        .map(m ->
            Map.<String, Object>of(
                "name", m.name(),
                "model", m.name(),
                "digest", m.digest(),
                "size", m.size(),
                "details",
                    Map.of(
                        "family", m.family(),
                        "parameter_size", "4.0B",
                        "quantization_level", "Q4_K_M")))
        .toList();
  }

  private List<Map<String, Object>> ps() {
    return loaded.stream()
        .filter(models::containsKey)
        .map(n -> {
          long size = models.get(n).size() + 600_000_000L;
          return Map.<String, Object>of(
              "name", n,
              "size", size,
              "size_vram", size,
              "expires_at", "2026-11-29T12:00:00Z",
              "context_length", 8192);
        })
        .toList();
  }

  private void show(HttpExchange ex, String name) throws IOException {
    Model m = models.get(name);
    if (m == null) {
      json(ex, 404, Map.of("error", "model '" + name + "' not found"));
      return;
    }
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("capabilities", m.capabilities());
    body.put("model_info", m.modelInfo());
    if (m.thinkingValues() != null) {
      body.put("thinking", Map.of("values", m.thinkingValues()));
    }
    json(ex, 200, body);
  }

  private void generate(HttpExchange ex, JsonNode body) throws IOException {
    String model = body.path("model").asString();
    if (!models.containsKey(model)) {
      json(ex, 404, Map.of("error", "model '" + model + "' not found"));
      return;
    }
    if (body.path("keep_alive").asString("").equals("0")
        || body.path("keep_alive").asInt(-1) == 0) {
      loaded.remove(model);
      json(ex, 200, Map.of("model", model, "done", true, "done_reason", "unload"));
    } else {
      markLoaded(model);
      json(ex, 200, Map.of("model", model, "done", true, "done_reason", "load"));
    }
  }

  /**
   * Deterministic test embedding: hashed bag of lower-cased words (camelCase split), L2-normalised.
   * Texts sharing words are close, so vector-search tests are meaningful without a real model.
   */
  public static float[] bagOfWords(String text, int dim) {
    float[] v = new float[dim];
    String spaced = text.replaceAll("([a-z0-9])([A-Z])", "$1 $2");
    for (String w : spaced.toLowerCase(java.util.Locale.ROOT).split("[^a-z0-9]+")) {
      if (w.length() < 2) continue;
      v[Math.floorMod(w.hashCode(), dim)] += 1f;
    }
    double norm = 0;
    for (float x : v) norm += x * x;
    if (norm == 0) {
      v[0] = 1f;
      return v;
    }
    float inv = (float) (1 / Math.sqrt(norm));
    for (int i = 0; i < dim; i++) v[i] *= inv;
    return v;
  }

  private void embed(HttpExchange ex, JsonNode body) throws IOException {
    String model = body.path("model").asString();
    if (!models.containsKey(model)) {
      json(ex, 404, Map.of("error", "model '" + model + "' not found"));
      return;
    }
    List<float[]> vectors = new ArrayList<>();
    for (JsonNode input : body.path("input")) {
      vectors.add(bagOfWords(input.asString(), embeddingDim));
    }
    if (!isZero(body.path("keep_alive"))) {
      markLoaded(model);
    }
    json(
        ex,
        200,
        Map.of(
            "model",
            model,
            "embeddings",
            vectors,
            "load_duration",
            5_000_000L,
            "total_duration",
            20_000_000L,
            "prompt_eval_count",
            3));
  }

  private void chat(HttpExchange ex, JsonNode body) throws IOException {
    String model = body.path("model").asString();
    if (!models.containsKey(model)) {
      json(ex, 404, Map.of("error", "model '" + model + "' not found"));
      return;
    }
    ChatScript script;
    synchronized (chatQueue) {
      script = chatQueue.isEmpty() ? defaultChat : chatQueue.removeFirst();
    }
    if (script.loadMs() > 0) {
      try {
        Thread.sleep(script.loadMs());
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        return;
      }
    }
    if (script.status() != 200) {
      byte[] bytes = script.errorBody().getBytes(StandardCharsets.UTF_8);
      ex.getResponseHeaders().add("Content-Type", "application/json");
      ex.sendResponseHeaders(script.status(), bytes.length);
      ex.getResponseBody().write(bytes);
      return;
    }
    if (!isZero(body.path("keep_alive"))) {
      markLoaded(model);
    }
    ex.getResponseHeaders().add("Content-Type", "application/x-ndjson");
    ex.sendResponseHeaders(200, 0);
    OutputStream out = ex.getResponseBody();
    for (String line : script.lines()) {
      if (script.delayMs() > 0) {
        try {
          Thread.sleep(script.delayMs());
        } catch (InterruptedException e) {
          Thread.currentThread().interrupt();
          return;
        }
      }
      try {
        out.write((line + "\n").getBytes(StandardCharsets.UTF_8));
        out.flush();
      } catch (IOException e) {
        return; // client went away (cancel / timeout)
      }
    }
  }

  private static boolean isZero(JsonNode keepAlive) {
    return keepAlive.isNumber() ? keepAlive.asInt() == 0 : keepAlive.asString("").equals("0");
  }

  private static void json(HttpExchange ex, int status, Object body) throws IOException {
    byte[] bytes = JSON.writeValueAsBytes(body);
    ex.getResponseHeaders().add("Content-Type", "application/json; charset=utf-8");
    ex.sendResponseHeaders(status, bytes.length);
    ex.getResponseBody().write(bytes);
  }

  private static String quote(String s) {
    return JSON.writeValueAsString(s);
  }
}
