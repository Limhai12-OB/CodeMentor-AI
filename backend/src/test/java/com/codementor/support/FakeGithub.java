package com.codementor.support;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Test-only fake of the GitHub REST endpoints the importer uses: repository metadata, commit
 * resolution and the zipball redirect to a download host (docs.github.com REST API shapes).
 */
public final class FakeGithub implements AutoCloseable {

  public enum Mode {
    OK,
    NOT_FOUND,
    RATE_LIMITED,
    REDIRECT_TO_FOREIGN_HOST
  }

  public static final String SHA = "0123456789abcdef0123456789abcdef01234567";

  private final HttpServer server;
  private final AtomicInteger requests = new AtomicInteger();
  private volatile Mode mode = Mode.OK;
  private volatile byte[] zipball = new byte[0];
  private volatile CountDownLatch hold;
  private volatile CountDownLatch downloadStarted = new CountDownLatch(1);

  public FakeGithub() {
    try {
      server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    } catch (IOException e) {
      throw new IllegalStateException(e);
    }
    server.setExecutor(Executors.newCachedThreadPool());
    server.createContext("/", this::handle);
    server.start();
  }

  public String url() {
    return "http://127.0.0.1:" + server.getAddress().getPort();
  }

  public void reset() {
    mode = Mode.OK;
    requests.set(0);
    hold = null;
    downloadStarted = new CountDownLatch(1);
  }

  public void mode(Mode m) {
    mode = m;
  }

  public void zipball(byte[] bytes) {
    zipball = bytes;
  }

  /** Holds the archive download until {@link #release()} (to test cancellation mid-import). */
  public void holdDownload() {
    hold = new CountDownLatch(1);
  }

  public void release() {
    if (hold != null) hold.countDown();
  }

  public boolean awaitDownloadStarted() throws InterruptedException {
    return downloadStarted.await(10, TimeUnit.SECONDS);
  }

  public int requests() {
    return requests.get();
  }

  @Override
  public void close() {
    server.stop(0);
  }

  private void handle(HttpExchange ex) throws IOException {
    try (ex) {
      requests.incrementAndGet();
      String path = ex.getRequestURI().getPath();
      if (!"CodeMentor-AI".equals(ex.getRequestHeaders().getFirst("User-Agent"))) {
        send(ex, 400, "{\"message\":\"bad user agent\"}");
        return;
      }
      if (mode == Mode.NOT_FOUND) {
        send(ex, 404, "{\"message\":\"Not Found\"}");
        return;
      }
      if (mode == Mode.RATE_LIMITED) {
        ex.getResponseHeaders().add("X-RateLimit-Remaining", "0");
        ex.getResponseHeaders()
            .add("X-RateLimit-Reset", String.valueOf(System.currentTimeMillis() / 1000 + 600));
        send(ex, 403, "{\"message\":\"API rate limit exceeded\"}");
        return;
      }
      if (path.matches("/repos/[^/]+/[^/]+")) {
        String[] p = path.split("/");
        send(
            ex,
            200,
            "{\"name\":\""
                + p[3]
                + "\",\"owner\":{\"login\":\""
                + p[2]
                + "\"},\"default_branch\":\"main\",\"size\":42,\"private\":false}");
      } else if (path.matches("/repos/[^/]+/[^/]+/commits/.+")) {
        send(ex, 200, "{\"sha\":\"" + SHA + "\"}");
      } else if (path.matches("/repos/[^/]+/[^/]+/zipball/[0-9a-f]{40}")) {
        String location =
            mode == Mode.REDIRECT_TO_FOREIGN_HOST
                ? "http://169.254.169.254/latest/meta-data"
                : url() + "/codeload/archive.zip";
        ex.getResponseHeaders().add("Location", location);
        ex.sendResponseHeaders(302, -1);
      } else if (path.equals("/codeload/archive.zip")) {
        downloadStarted.countDown();
        CountDownLatch h = hold;
        if (h != null) {
          try {
            h.await(30, TimeUnit.SECONDS);
          } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
          }
        }
        ex.getResponseHeaders().add("Content-Type", "application/zip");
        ex.sendResponseHeaders(200, zipball.length);
        ex.getResponseBody().write(zipball);
      } else {
        send(ex, 404, "{\"message\":\"Not Found\"}");
      }
    }
  }

  private static void send(HttpExchange ex, int status, String json) throws IOException {
    byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
    ex.getResponseHeaders().add("Content-Type", "application/json");
    ex.sendResponseHeaders(status, bytes.length);
    ex.getResponseBody().write(bytes);
  }
}
