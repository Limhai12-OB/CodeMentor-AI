package com.codementor.ai.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.codementor.ai.internal.OllamaApi.ChatCall;
import com.codementor.ai.internal.OllamaApi.Message;
import com.codementor.ai.internal.OllamaClient.CallTimeouts;
import com.codementor.ai.internal.OllamaClient.CancelToken;
import com.codementor.support.FakeOllama;
import com.codementor.support.FakeOllama.ChatScript;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** OllamaClient against the documented API shapes (FR-131–FR-135; MODEL_ROUTING.md §7). */
class OllamaClientTest {

  private static FakeOllama fake;
  private static OllamaClient client;
  private static final CallTimeouts FAST =
      new CallTimeouts(Duration.ofSeconds(5), Duration.ofMillis(600), Duration.ofSeconds(10));

  @BeforeAll
  static void start() {
    fake = new FakeOllama();
    var timeouts =
        new AiProperties.Timeouts(
            Duration.ofSeconds(1),
            Duration.ofSeconds(2),
            Duration.ofSeconds(2),
            Duration.ofSeconds(5),
            Duration.ofSeconds(5),
            Duration.ofSeconds(2),
            Duration.ofSeconds(10),
            Duration.ofSeconds(2));
    client = new OllamaClient(JsonMapper.builder().build(), new AiProperties(fake.url(), timeouts));
  }

  @AfterAll
  static void stop() throws Exception {
    client.destroy();
    fake.close();
  }

  @AfterEach
  void reset() {
    fake.resetModels();
  }

  private static ChatCall call(String model) {
    return new ChatCall(
        model, List.of(new Message("user", "hi")), null, Map.of("num_ctx", 4096), null, "5m");
  }

  @Test
  void discoveryParsesTagsShowAndPs() {
    assertThat(client.version()).isEqualTo("0.40.11");
    assertThat(client.tags())
        .extracting(OllamaApi.TagModel::name)
        .contains("qwen3:4b", "bge-m3:latest");
    var show = client.show("qwen3:4b");
    assertThat(show.capabilities()).contains("completion", "thinking");
    assertThat(show.thinkingValues().toString()).isEqualTo("[true]");
    assertThat(show.modelInfo().get("qwen3.block_count").asInt()).isEqualTo(36);
    fake.markLoaded("qwen3:4b");
    assertThat(client.ps())
        .singleElement()
        .satisfies(m -> {
          assertThat(m.name()).isEqualTo("qwen3:4b");
          assertThat(m.contextLength()).isEqualTo(8192);
        });
    client.unload("qwen3:4b");
    assertThat(fake.loaded()).isEmpty();
  }

  @Test
  void chatStreamsThinkingAndContentSeparately() {
    fake.enqueueChat(ChatScript.ok("Let me think.", "The answer is 42."));
    StringBuilder thinking = new StringBuilder();
    StringBuilder content = new StringBuilder();
    var outcome =
        client.chat(
            call("qwen3:4b"),
            FAST,
            new OllamaClient.StreamSink() {
              @Override
              public void thinking(String delta) {
                thinking.append(delta);
              }

              @Override
              public void content(String delta) {
                content.append(delta);
              }
            },
            new CancelToken());
    assertThat(outcome.thinking()).isEqualTo("Let me think.").isEqualTo(thinking.toString());
    assertThat(outcome.content()).isEqualTo("The answer is 42.").isEqualTo(content.toString());
    assertThat(outcome.doneReason()).isEqualTo("stop");
    assertThat(outcome.stats().evalCount()).isEqualTo(10);
    assertThat(outcome.stats().tokensPerSecond()).isEqualTo(20.0);
    assertThat(outcome.firstTokenMs()).isNotNull();
    assertThat(outcome.firstContentMs()).isGreaterThanOrEqualTo(outcome.firstTokenMs());
    var sent = fake.requests("/api/chat").getLast();
    assertThat(sent.path("stream").asBoolean()).isTrue();
    assertThat(sent.path("options").path("num_ctx").asInt()).isEqualTo(4096);
    assertThat(sent.has("think")).isFalse();
  }

  @Test
  void httpErrorsKeepStatusAndOllamaMessage() {
    fake.enqueueChat(
        ChatScript.httpError(500, "{\"error\":\"model requires more system memory\"}"));
    assertThatThrownBy(() -> client.chat(call("qwen3:4b"), FAST, sink(), new CancelToken()))
        .isInstanceOfSatisfying(
            OllamaCallException.class,
            e -> {
              assertThat(e.kind()).isEqualTo(OllamaCallException.Kind.HTTP_ERROR);
              assertThat(e.status()).isEqualTo(500);
              assertThat(e.getMessage()).contains("more system memory");
            });
    assertThatThrownBy(() -> client.show("missing:1b"))
        .isInstanceOfSatisfying(
            OllamaCallException.class, e -> assertThat(e.status()).isEqualTo(404));
  }

  @Test
  void errorLineInsideStreamIsReported() {
    fake.enqueueChat(
        new ChatScript(
            List.of(
                "{\"message\":{\"role\":\"assistant\",\"content\":\"par\"},\"done\":false}",
                "{\"error\":\"an error was encountered while running the model\"}"),
            0,
            200,
            null));
    assertThatThrownBy(() -> client.chat(call("qwen3:4b"), FAST, sink(), new CancelToken()))
        .isInstanceOfSatisfying(
            OllamaCallException.class,
            e -> assertThat(e.kind()).isEqualTo(OllamaCallException.Kind.STREAM_ERROR));
  }

  @Test
  void truncatedStreamIsAProtocolError() {
    fake.enqueueChat(
        new ChatScript(
            List.of("{\"message\":{\"role\":\"assistant\",\"content\":\"par\"},\"done\":false}"),
            0,
            200,
            null));
    assertThatThrownBy(() -> client.chat(call("qwen3:4b"), FAST, sink(), new CancelToken()))
        .isInstanceOfSatisfying(
            OllamaCallException.class,
            e -> assertThat(e.kind()).isEqualTo(OllamaCallException.Kind.PROTOCOL));
  }

  @Test
  void idleStreamTimesOut() {
    fake.enqueueChat(ChatScript.ok(null, "slow answer").slow(1500));
    long start = System.nanoTime();
    assertThatThrownBy(() -> client.chat(call("qwen3:4b"), FAST, sink(), new CancelToken()))
        .isInstanceOfSatisfying(
            OllamaCallException.class,
            e -> assertThat(e.kind()).isEqualTo(OllamaCallException.Kind.TIMEOUT));
    assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(4));
  }

  @Test
  void cancelWorksWhileTheModelIsStillLoading_AC_DD_06() throws Exception {
    fake.enqueueChat(ChatScript.ok(null, "late answer").coldLoad(8_000));
    CancelToken token = new CancelToken();
    var future =
        CompletableFuture.supplyAsync(() ->
            client.chat(
                call("qwen3:4b"),
                new CallTimeouts(
                    Duration.ofSeconds(30), Duration.ofSeconds(30), Duration.ofSeconds(60)),
                new OllamaClient.StreamSink() {
                  @Override
                  public void thinking(String delta) {}

                  @Override
                  public void content(String delta) {}
                },
                token));
    Thread.sleep(300); // the request is waiting for its first byte
    long stopAt = System.nanoTime();
    token.cancel();
    var outcome = future.get(5, java.util.concurrent.TimeUnit.SECONDS);
    assertThat(Duration.ofNanos(System.nanoTime() - stopAt)).isLessThan(Duration.ofSeconds(1));
    assertThat(outcome.cancelled()).isTrue();
    assertThat(outcome.content()).isEmpty();
  }

  @Test
  void cancelStopsTheStreamAndReturnsPartialContent() throws Exception {
    fake.enqueueChat(ChatScript.ok(null, "a long answer that keeps going and going").slow(150));
    CancelToken token = new CancelToken();
    StringBuilder content = new StringBuilder();
    var future =
        CompletableFuture.supplyAsync(() ->
            client.chat(
                call("qwen3:4b"),
                new CallTimeouts(
                    Duration.ofSeconds(5), Duration.ofSeconds(5), Duration.ofSeconds(30)),
                new OllamaClient.StreamSink() {
                  @Override
                  public void thinking(String delta) {}

                  @Override
                  public void content(String delta) {
                    synchronized (content) {
                      content.append(delta);
                    }
                  }
                },
                token));
    long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
    while (content.isEmpty() && System.nanoTime() < deadline) {
      Thread.sleep(10);
    }
    token.cancel();
    var outcome = future.get();
    assertThat(outcome.cancelled()).isTrue();
    assertThat(outcome.content())
        .isNotEmpty()
        .isNotEqualTo("a long answer that keeps going and going");
  }

  @Test
  void embeddingsReturnOneVectorPerInput() {
    var response = client.embed("bge-m3:latest", List.of("a", "b"), "0");
    assertThat(response.embeddings()).hasSize(2).allSatisfy(v -> assertThat(v).hasSize(1024));
    assertThat(fake.loaded()).isEmpty(); // keep_alive 0 → not resident
  }

  @Test
  void unreachableServerIsReportedAsUnreachable() {
    var timeouts =
        new AiProperties.Timeouts(
            Duration.ofMillis(500),
            Duration.ofSeconds(1),
            Duration.ofSeconds(1),
            Duration.ofSeconds(1),
            Duration.ofSeconds(1),
            Duration.ofSeconds(1),
            Duration.ofSeconds(1),
            Duration.ofSeconds(1));
    var other =
        new OllamaClient(
            JsonMapper.builder().build(), new AiProperties("http://127.0.0.1:1", timeouts));
    try {
      assertThatThrownBy(other::version)
          .isInstanceOfSatisfying(
              OllamaCallException.class,
              e -> assertThat(e.kind()).isEqualTo(OllamaCallException.Kind.UNREACHABLE));
    } finally {
      other.destroy();
    }
  }

  private static OllamaClient.StreamSink sink() {
    return new OllamaClient.StreamSink() {
      @Override
      public void thinking(String delta) {}

      @Override
      public void content(String delta) {}
    };
  }
}
