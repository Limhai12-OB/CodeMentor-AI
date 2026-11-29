package com.codementor.ai.internal;

import com.codementor.ai.TaskType;
import com.codementor.ai.internal.AiSettings.MemoryMode;
import com.codementor.ai.internal.AiSettings.Route;
import com.codementor.ai.internal.AiSettings.Runtime;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** JDBC access to {@code ai_runtime_config} and {@code model_route}, with a small read cache. */
@Repository
class AiSettingsStore {

  private final JdbcClient jdbc;
  private volatile Runtime runtimeCache;
  private volatile Map<TaskType, Route> routesCache;

  AiSettingsStore(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  Optional<Runtime> findRuntime() {
    return jdbc.sql("SELECT * FROM ai_runtime_config WHERE id = 1")
        .query(this::mapRuntime)
        .optional();
  }

  Runtime runtime() {
    Runtime cached = runtimeCache;
    if (cached == null) {
      cached =
          findRuntime().orElseThrow(() -> new IllegalStateException("AI settings not initialised"));
      runtimeCache = cached;
    }
    return cached;
  }

  Map<TaskType, Route> routes() {
    Map<TaskType, Route> cached = routesCache;
    if (cached == null) {
      Map<TaskType, Route> loaded = new EnumMap<>(TaskType.class);
      jdbc.sql("SELECT * FROM model_route")
          .query(this::mapRoute)
          .list()
          .forEach(r -> loaded.put(r.task(), r));
      cached = Map.copyOf(loaded);
      routesCache = cached;
    }
    return cached;
  }

  Route route(TaskType task) {
    Route route = routes().get(task);
    if (route == null) {
      throw new IllegalStateException("No route for " + task);
    }
    return route;
  }

  void insertRuntimeIfAbsent(String baseUrl) {
    jdbc.sql(
            "INSERT INTO ai_runtime_config (id, ollama_base_url) VALUES (1, :url) ON CONFLICT (id) DO NOTHING")
        .param("url", baseUrl)
        .update();
    invalidate();
  }

  void insertRouteIfAbsent(Route r) {
    upsertRoute(r, false);
  }

  void upsertRoute(Route r) {
    upsertRoute(r, true);
  }

  private void upsertRoute(Route r, boolean overwrite) {
    jdbc.sql(
            """
            INSERT INTO model_route (task_type, model_name, fallback_model, temperature, num_ctx, num_predict,
                                     seed, think, embedding_dim, updated_at)
            VALUES (:task, :model, :fallback, :temperature, :numCtx, :numPredict, :seed, :think, :dim, now())
            ON CONFLICT (task_type) DO\s\
            """
                + (overwrite
                    ? """
                    UPDATE SET model_name = EXCLUDED.model_name, fallback_model = EXCLUDED.fallback_model,
                    temperature = EXCLUDED.temperature, num_ctx = EXCLUDED.num_ctx,
                    num_predict = EXCLUDED.num_predict, seed = EXCLUDED.seed, think = EXCLUDED.think,
                    embedding_dim = EXCLUDED.embedding_dim, updated_at = now()\
                    """
                    : " NOTHING"))
        .param("task", r.task().name())
        .param("model", r.model())
        .param("fallback", r.fallbackModel())
        .param("temperature", r.temperature())
        .param("numCtx", r.numCtx())
        .param("numPredict", r.numPredict())
        .param("seed", r.seed())
        .param("think", r.think())
        .param("dim", r.embeddingDim())
        .update();
    invalidate();
  }

  /** Optimistic update of the connection; returns false if {@code expectedVersion} is stale. */
  boolean updateConnection(String baseUrl, Integer expectedVersion) {
    int n =
        jdbc.sql(
                """
                UPDATE ai_runtime_config SET ollama_base_url = :url, connection_version = connection_version + 1,
                  updated_at = now()
                WHERE id = 1 AND (CAST(:expected AS integer) IS NULL OR connection_version = :expected)
                """)
            .param("url", baseUrl)
            .param("expected", expectedVersion)
            .update();
    invalidate();
    return n == 1;
  }

  boolean bumpRoutingVersion(Integer expectedVersion) {
    int n =
        jdbc.sql(
                """
                UPDATE ai_runtime_config SET routing_version = routing_version + 1, updated_at = now()
                WHERE id = 1 AND (CAST(:expected AS integer) IS NULL OR routing_version = :expected)
                """)
            .param("expected", expectedVersion)
            .update();
    invalidate();
    return n == 1;
  }

  boolean updateRuntime(Runtime r, Integer expectedVersion) {
    int n =
        jdbc.sql(
                """
                UPDATE ai_runtime_config SET memory_mode = :mode, keep_alive = :keepAlive,
                  memory_ceiling_bytes = :ceiling, max_concurrent_generations = :concurrency,
                  thinking_allowance_tokens = :allowance, warm_on_open = :warm,
                  prefetch_next_lesson = :prefetch, show_thinking = :showThinking,
                  coach_notes_enabled = :coach, runtime_version = runtime_version + 1, updated_at = now()
                WHERE id = 1 AND (CAST(:expected AS integer) IS NULL OR runtime_version = :expected)
                """)
            .param("mode", r.memoryMode().name())
            .param("keepAlive", r.keepAlive())
            .param("ceiling", r.memoryCeilingBytes())
            .param("concurrency", r.maxConcurrentGenerations())
            .param("allowance", r.thinkingAllowanceTokens())
            .param("warm", r.warmOnOpen())
            .param("prefetch", r.prefetchNextLesson())
            .param("showThinking", r.showThinking())
            .param("coach", r.coachNotesEnabled())
            .param("expected", expectedVersion)
            .update();
    invalidate();
    return n == 1;
  }

  /** Restores defaults for runtime values and routes (keeps nothing user-specific). */
  void resetToDefaults(String baseUrl) {
    jdbc.sql(
            """
            UPDATE ai_runtime_config SET ollama_base_url = :url, memory_mode = 'BALANCED', keep_alive = '5m',
              memory_ceiling_bytes = :ceiling, max_concurrent_generations = 1, thinking_allowance_tokens = 1024,
              warm_on_open = true, prefetch_next_lesson = true, show_thinking = false, coach_notes_enabled = false,
              connection_version = connection_version + 1, routing_version = routing_version + 1,
              runtime_version = runtime_version + 1, updated_at = now()
            WHERE id = 1
            """)
        .param("url", baseUrl)
        .param("ceiling", AiSettings.DEFAULT_MEMORY_CEILING)
        .update();
    AiSettings.defaultRoutes().values().forEach(this::upsertRoute);
    invalidate();
  }

  void invalidate() {
    runtimeCache = null;
    routesCache = null;
  }

  private Runtime mapRuntime(ResultSet rs, int n) throws SQLException {
    return new Runtime(
        rs.getString("ollama_base_url"),
        MemoryMode.valueOf(rs.getString("memory_mode")),
        rs.getString("keep_alive"),
        rs.getLong("memory_ceiling_bytes"),
        rs.getInt("max_concurrent_generations"),
        rs.getInt("thinking_allowance_tokens"),
        rs.getBoolean("warm_on_open"),
        rs.getBoolean("prefetch_next_lesson"),
        rs.getBoolean("show_thinking"),
        rs.getBoolean("coach_notes_enabled"),
        rs.getBoolean("log_prompts"),
        rs.getInt("connection_version"),
        rs.getInt("routing_version"),
        rs.getInt("runtime_version"));
  }

  private Route mapRoute(ResultSet rs, int n) throws SQLException {
    return new Route(
        TaskType.valueOf(rs.getString("task_type")),
        rs.getString("model_name"),
        rs.getString("fallback_model"),
        rs.getBigDecimal("temperature"),
        (Integer) rs.getObject("num_ctx"),
        (Integer) rs.getObject("num_predict"),
        (Integer) rs.getObject("seed"),
        (Boolean) rs.getObject("think"),
        (Integer) rs.getObject("embedding_dim"));
  }
}
