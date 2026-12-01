package com.codementor.ai.internal;

import com.codementor.ai.internal.OllamaApi.ChatCall;
import com.codementor.ai.internal.OllamaApi.ChatOutcome;
import com.codementor.ai.internal.OllamaApi.EmbedResponse;
import com.codementor.ai.internal.OllamaApi.RunningModel;
import com.codementor.ai.internal.OllamaApi.ShowResponse;
import com.codementor.ai.internal.OllamaApi.Stats;
import com.codementor.ai.internal.OllamaApi.TagModel;
import com.codementor.ai.internal.OllamaCallException.Kind;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.ConnectException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.channels.UnresolvedAddressException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Thin client for the documented Ollama REST API (ADR-5, MODEL_ROUTING.md §7). Uses the JDK
 * HttpClient; streaming responses are NDJSON read line by line. Error bodies are parsed defensively
 * because their format is not documented ([Verify M2]).
 */
@Component
class OllamaClient implements DisposableBean {

  /**
   * Response bounds (QA-005): Ollama could be any server the user confirmed, so nothing it sends is
   * read without a limit. JSON bodies allow large embedding batches; a stream line is one small
   * chunk; the accumulated answer is far above any configured output budget.
   */
  static final int MAX_JSON_BYTES = 32 * 1024 * 1024;

  static final int MAX_LINE_CHARS = 1024 * 1024;
  static final int MAX_ANSWER_CHARS = 8 * 1024 * 1024;

  /** Cancels a running stream by closing its connection. */
  static final class CancelToken {
    private final AtomicBoolean cancelled = new AtomicBoolean();
    private volatile Runnable onCancel = () -> {};

    void cancel() {
      if (cancelled.compareAndSet(false, true)) {
        onCancel.run();
      }
    }

    boolean isCancelled() {
      return cancelled.get();
    }

    void onCancel(Runnable action) {
      this.onCancel = action;
      if (cancelled.get()) {
        action.run();
      }
    }
  }

  /** Receives stream deltas. */
  interface StreamSink {
    void thinking(String delta);

    void content(String delta);
  }

  /** Per-call timeouts. */
  record CallTimeouts(Duration firstByte, Duration idle, Duration total) {}

  private final JsonMapper json;
  private final AiProperties properties;
  private final HttpClient http;
  private final ScheduledExecutorService watchdog =
      Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "ollama-watchdog");
        t.setDaemon(true);
        return t;
      });
  private volatile Supplier<String> baseUrl;

  OllamaClient(JsonMapper json, AiProperties properties) {
    this.json = json;
    this.properties = properties;
    this.http =
        HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(properties.timeouts().connect())
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();
    this.baseUrl = properties::defaultOllamaUrl;
  }

  /** The configured base URL is read on every call, so settings changes apply immediately. */
  void setBaseUrlSupplier(Supplier<String> supplier) {
    this.baseUrl = supplier;
  }

  // ---------------------------------------------------------------- discovery

  String version() {
    return version(baseUrl.get());
  }

  /** {@code GET /api/version} against an explicit URL (connection test without saving). */
  String version(String url) {
    JsonNode body = getJson(url, "/api/version", properties.timeouts().status());
    return text(body, "version");
  }

  List<TagModel> tags() {
    JsonNode body = getJson(baseUrl.get(), "/api/tags", properties.timeouts().status());
    List<TagModel> result = new ArrayList<>();
    for (JsonNode m : body.path("models")) {
      JsonNode d = m.path("details");
      result.add(
          new TagModel(
              text(m, "name"),
              text(m, "digest"),
              m.path("size").asLong(0),
              text(d, "family"),
              text(d, "parameter_size"),
              text(d, "quantization_level")));
    }
    return result;
  }

  ShowResponse show(String model) {
    ObjectNode request = json.createObjectNode().put("model", model);
    JsonNode body = postJson("/api/show", request, properties.timeouts().show());
    List<String> capabilities = new ArrayList<>();
    body.path("capabilities").forEach(c -> capabilities.add(c.asString()));
    Map<String, JsonNode> info = new LinkedHashMap<>();
    JsonNode modelInfo = body.path("model_info");
    for (Iterator<Map.Entry<String, JsonNode>> it = modelInfo.properties().iterator();
        it.hasNext(); ) {
      Map.Entry<String, JsonNode> e = it.next();
      info.put(e.getKey(), e.getValue());
    }
    JsonNode thinking = body.path("thinking").path("values");
    return new ShowResponse(capabilities, thinking.isMissingNode() ? null : thinking, info);
  }

  List<RunningModel> ps() {
    JsonNode body = getJson(baseUrl.get(), "/api/ps", properties.timeouts().status());
    List<RunningModel> result = new ArrayList<>();
    for (JsonNode m : body.path("models")) {
      result.add(
          new RunningModel(
              text(m, "name"),
              m.path("size").asLong(0),
              m.path("size_vram").asLong(0),
              text(m, "expires_at"),
              m.hasNonNull("context_length") ? m.get("context_length").asInt() : null));
    }
    return result;
  }

  // ---------------------------------------------------------------- model memory

  /** Unloads a model: {@code POST /api/generate {"model", "keep_alive": 0}} (documented). */
  void unload(String model) {
    ObjectNode request = json.createObjectNode().put("model", model).put("keep_alive", 0);
    postJson("/api/generate", request, properties.timeouts().show());
  }

  /** Loads a model without generating: {@code POST /api/generate {"model"}} (documented). */
  void load(String model, String keepAlive) {
    ObjectNode request = json.createObjectNode().put("model", model);
    putKeepAlive(request, keepAlive);
    postJson("/api/generate", request, properties.timeouts().firstByte());
  }

  // ---------------------------------------------------------------- embeddings

  EmbedResponse embed(String model, List<String> inputs, String keepAlive) {
    ObjectNode request = json.createObjectNode().put("model", model).put("truncate", true);
    ArrayNode input = request.putArray("input");
    inputs.forEach(input::add);
    putKeepAlive(request, keepAlive);
    JsonNode body = postJson("/api/embed", request, properties.timeouts().embed());
    List<float[]> vectors = new ArrayList<>();
    for (JsonNode v : body.path("embeddings")) {
      float[] vector = new float[v.size()];
      for (int i = 0; i < vector.length; i++) {
        vector[i] = (float) v.get(i).asDouble();
      }
      vectors.add(vector);
    }
    if (vectors.size() != inputs.size()) {
      throw new OllamaCallException(
          Kind.PROTOCOL, "Expected " + inputs.size() + " embeddings, got " + vectors.size());
    }
    return new EmbedResponse(
        vectors,
        longOrNull(body, "load_duration"),
        longOrNull(body, "total_duration"),
        intOrNull(body, "prompt_eval_count"));
  }

  // ---------------------------------------------------------------- chat

  /**
   * Streams {@code POST /api/chat} and accumulates the result. Thinking and content deltas are
   * forwarded to {@code sink}. Cancellation closes the connection; whether Ollama then stops
   * generating server-side is not documented ([Verify M2], MODEL_ROUTING.md §7.8).
   */
  ChatOutcome chat(ChatCall call, CallTimeouts timeouts, StreamSink sink, CancelToken cancel) {
    ObjectNode body = json.createObjectNode().put("model", call.model()).put("stream", true);
    ArrayNode messages = body.putArray("messages");
    call.messages()
        .forEach(m -> messages.addObject().put("role", m.role()).put("content", m.content()));
    if (call.format() != null) {
      body.set("format", call.format());
    }
    if (call.think() != null) {
      body.put("think", call.think());
    }
    if (call.options() != null && !call.options().isEmpty()) {
      body.set("options", json.valueToTree(call.options()));
    }
    putKeepAlive(body, call.keepAlive());

    HttpRequest request =
        HttpRequest.newBuilder(resolve(baseUrl.get(), "/api/chat"))
            .timeout(timeouts.firstByte())
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)))
            .build();

    long start = System.nanoTime();
    // Stop must work before the first byte too (a cold model load can take ~10 s, AC-DD-06): the
    // request is sent asynchronously, and cancelling aborts it while Ollama is still loading.
    java.util.concurrent.CompletableFuture<HttpResponse<InputStream>> pending =
        http.sendAsync(request, HttpResponse.BodyHandlers.ofInputStream());
    cancel.onCancel(() -> pending.cancel(true));
    HttpResponse<InputStream> response;
    try {
      response = await(pending);
    } catch (java.util.concurrent.CancellationException | OllamaCallException e) {
      // The JDK reports our own cancel as a failed request ("Request cancelled"): that's a stop.
      if (!(e instanceof java.util.concurrent.CancellationException) && !cancel.isCancelled())
        throw e;
      return new ChatOutcome(
          "", "", null, null, null, null, (System.nanoTime() - start) / 1_000_000, true);
    }
    if (cancel.isCancelled()) {
      closeQuietly(response.body());
      return new ChatOutcome(
          "", "", null, null, null, null, (System.nanoTime() - start) / 1_000_000, true);
    }
    if (response.statusCode() / 100 != 2) {
      throw httpError(response.statusCode(), readQuietly(response.body()));
    }

    InputStream stream = response.body();
    AtomicLong lastActivity = new AtomicLong(System.nanoTime());
    AtomicBoolean timedOut = new AtomicBoolean();
    Runnable close = () -> closeQuietly(stream);
    cancel.onCancel(close);
    long idleNs = timeouts.idle().toNanos();
    long totalNs = timeouts.total().toNanos();
    ScheduledFuture<?> guard =
        watchdog.scheduleAtFixedRate(
            () -> {
              long now = System.nanoTime();
              if (now - lastActivity.get() > idleNs || now - start > totalNs) {
                timedOut.set(true);
                close.run();
              }
            },
            200,
            200,
            TimeUnit.MILLISECONDS);

    StringBuilder content = new StringBuilder();
    StringBuilder thinking = new StringBuilder();
    Long firstToken = null;
    Long firstContent = null;
    String doneReason = null;
    Stats stats = null;
    boolean done = false;
    try (BufferedReader reader =
        new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
      String line;
      while ((line = readLine(reader, MAX_LINE_CHARS)) != null) {
        lastActivity.set(System.nanoTime());
        if (line.isBlank()) {
          continue;
        }
        JsonNode chunk = parseLine(line);
        if (chunk.hasNonNull("error")) {
          throw new OllamaCallException(
              Kind.STREAM_ERROR, 0, snippet(chunk.get("error").asString()), null);
        }
        JsonNode message = chunk.path("message");
        String t = message.path("thinking").asString("");
        String c = message.path("content").asString("");
        long elapsedMs = (System.nanoTime() - start) / 1_000_000;
        if (!t.isEmpty()) {
          if (firstToken == null) firstToken = elapsedMs;
          thinking.append(t);
          if (thinking.length() + content.length() > MAX_ANSWER_CHARS) tooLarge();
          sink.thinking(t);
        }
        if (!c.isEmpty()) {
          if (firstToken == null) firstToken = elapsedMs;
          if (firstContent == null) firstContent = elapsedMs;
          content.append(c);
          if (thinking.length() + content.length() > MAX_ANSWER_CHARS) tooLarge();
          sink.content(c);
        }
        if (chunk.path("done").asBoolean(false)) {
          done = true;
          doneReason = text(chunk, "done_reason");
          stats =
              new Stats(
                  longOrNull(chunk, "total_duration"),
                  longOrNull(chunk, "load_duration"),
                  intOrNull(chunk, "prompt_eval_count"),
                  longOrNull(chunk, "prompt_eval_duration"),
                  intOrNull(chunk, "eval_count"),
                  longOrNull(chunk, "eval_duration"));
          break;
        }
      }
    } catch (IOException e) {
      if (!cancel.isCancelled() && !timedOut.get()) {
        throw new OllamaCallException(Kind.UNREACHABLE, 0, "Connection to Ollama lost", e);
      }
    } finally {
      guard.cancel(false);
    }

    long wallMs = (System.nanoTime() - start) / 1_000_000;
    if (cancel.isCancelled()) {
      return new ChatOutcome(
          content.toString(),
          thinking.toString(),
          null,
          null,
          firstToken,
          firstContent,
          wallMs,
          true);
    }
    if (timedOut.get()) {
      throw new OllamaCallException(Kind.TIMEOUT, "The model stopped responding or took too long");
    }
    if (!done) {
      throw new OllamaCallException(Kind.PROTOCOL, "The stream ended before the model finished");
    }
    return new ChatOutcome(
        content.toString(),
        thinking.toString(),
        doneReason,
        stats,
        firstToken,
        firstContent,
        wallMs,
        false);
  }

  // ---------------------------------------------------------------- plumbing

  private JsonNode getJson(String base, String path, Duration timeout) {
    HttpRequest request =
        HttpRequest.newBuilder(resolve(base, path)).timeout(timeout).GET().build();
    return readJson(send(request, HttpResponse.BodyHandlers.ofInputStream()));
  }

  private JsonNode postJson(String path, JsonNode body, Duration timeout) {
    HttpRequest request =
        HttpRequest.newBuilder(resolve(baseUrl.get(), path))
            .timeout(timeout)
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)))
            .build();
    return readJson(send(request, HttpResponse.BodyHandlers.ofInputStream()));
  }

  private JsonNode readJson(HttpResponse<InputStream> response) {
    if (response.statusCode() / 100 != 2) {
      throw httpError(response.statusCode(), readQuietly(response.body()));
    }
    String body;
    try (InputStream in = response.body()) {
      body = readBounded(in, MAX_JSON_BYTES);
    } catch (IOException e) {
      throw new OllamaCallException(Kind.UNREACHABLE, 0, "Connection to Ollama lost", e);
    }
    try {
      return json.readTree(body);
    } catch (RuntimeException e) {
      throw new OllamaCallException(Kind.PROTOCOL, 0, "Unexpected response from Ollama", e);
    }
  }

  /** Reads at most {@code max} bytes; a longer body is a protocol error, not a memory problem. */
  static String readBounded(InputStream in, int max) throws IOException {
    byte[] bytes = in.readNBytes(max + 1);
    if (bytes.length > max) {
      throw new OllamaCallException(
          Kind.PROTOCOL,
          0,
          "Ollama's response is larger than " + (max / (1024 * 1024)) + " MB",
          null);
    }
    return new String(bytes, StandardCharsets.UTF_8);
  }

  /** One line of at most {@code max} characters, or null at the end of the stream. */
  static String readLine(BufferedReader reader, int max) throws IOException {
    StringBuilder line = new StringBuilder();
    int c;
    while ((c = reader.read()) != -1) {
      if (c == '\n') return line.toString();
      if (c != '\r') line.append((char) c);
      if (line.length() > max) {
        throw new OllamaCallException(
            Kind.PROTOCOL, 0, "A streamed line from Ollama is longer than allowed", null);
      }
    }
    return line.isEmpty() ? null : line.toString();
  }

  /** Waits for an async response, mapping failures like {@link #send}. */
  private static <T> HttpResponse<T> await(
      java.util.concurrent.CompletableFuture<HttpResponse<T>> pending) {
    try {
      return pending.get();
    } catch (java.util.concurrent.ExecutionException e) {
      Throwable cause = e.getCause();
      if (cause instanceof HttpConnectTimeoutException
          || cause instanceof ConnectException
          || cause instanceof UnresolvedAddressException)
        throw new OllamaCallException(Kind.UNREACHABLE, 0, "Ollama is not reachable", cause);
      if (cause instanceof HttpTimeoutException)
        throw new OllamaCallException(Kind.TIMEOUT, 0, "Ollama did not respond in time", cause);
      throw new OllamaCallException(Kind.UNREACHABLE, 0, "Ollama is not reachable", cause);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new OllamaCallException(Kind.CANCELLED, 0, "Interrupted", e);
    }
  }

  private <T> HttpResponse<T> send(HttpRequest request, HttpResponse.BodyHandler<T> handler) {
    try {
      return http.send(request, handler);
    } catch (HttpConnectTimeoutException | ConnectException | UnresolvedAddressException e) {
      throw new OllamaCallException(Kind.UNREACHABLE, 0, "Ollama is not reachable", e);
    } catch (HttpTimeoutException e) {
      throw new OllamaCallException(Kind.TIMEOUT, 0, "Ollama did not respond in time", e);
    } catch (IOException e) {
      throw new OllamaCallException(Kind.UNREACHABLE, 0, "Ollama is not reachable", e);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new OllamaCallException(Kind.CANCELLED, 0, "Interrupted", e);
    }
  }

  /** Error bodies are undocumented: use {@code error} if present, else a raw snippet. */
  private OllamaCallException httpError(int status, String body) {
    String message = body == null ? "" : body;
    try {
      JsonNode node = json.readTree(message);
      if (node.hasNonNull("error")) {
        message = node.get("error").asString();
      }
    } catch (RuntimeException ignored) {
      // not JSON: keep the raw text
    }
    return new OllamaCallException(Kind.HTTP_ERROR, status, snippet(message), null);
  }

  private JsonNode parseLine(String line) {
    try {
      return json.readTree(line);
    } catch (RuntimeException e) {
      throw new OllamaCallException(Kind.PROTOCOL, 0, "Malformed stream line from Ollama", e);
    }
  }

  private void putKeepAlive(ObjectNode node, String keepAlive) {
    if (keepAlive == null) {
      return;
    }
    if (keepAlive.matches("-?\\d+")) {
      node.put("keep_alive", Integer.parseInt(keepAlive));
    } else {
      node.put("keep_alive", keepAlive);
    }
  }

  /** {@link #uri} after applying the loopback alias (P10-10, Docker). */
  URI resolve(String base, String path) {
    return uri(aliased(base, properties.loopbackAlias()), path);
  }

  /** A local address (localhost, 127.0.0.1, ::1) through the alias host, when one is configured. */
  static String aliased(String base, String alias) {
    if (alias == null || alias.isBlank()) return base;
    return base.replaceFirst(
        "^(https?://)(localhost|127\\.0\\.0\\.1|\\[::1\\])(?=[:/]|$)", "$1" + alias);
  }

  static URI uri(String base, String path) {
    String b = base.endsWith("/") ? base.substring(0, base.length() - 1) : base;
    return URI.create(b + path);
  }

  private static String text(JsonNode node, String field) {
    JsonNode v = node.get(field);
    return v == null || v.isNull() ? null : v.asString();
  }

  private static Long longOrNull(JsonNode node, String field) {
    JsonNode v = node.get(field);
    return v == null || v.isNull() ? null : v.asLong();
  }

  private static Integer intOrNull(JsonNode node, String field) {
    JsonNode v = node.get(field);
    return v == null || v.isNull() ? null : v.asInt();
  }

  private static String snippet(String s) {
    return s == null ? "" : s.length() <= 300 ? s : s.substring(0, 300);
  }

  private static void tooLarge() {
    throw new OllamaCallException(
        Kind.PROTOCOL, 0, "Ollama's answer is larger than any configured output budget", null);
  }

  private static String readQuietly(InputStream in) {
    try (in) {
      return new String(in.readNBytes(4096), StandardCharsets.UTF_8);
    } catch (IOException e) {
      return "";
    }
  }

  private static void closeQuietly(InputStream in) {
    try {
      in.close();
    } catch (IOException ignored) {
      // closing to abort; nothing to do
    }
  }

  @Override
  public void destroy() {
    watchdog.shutdownNow();
  }
}
