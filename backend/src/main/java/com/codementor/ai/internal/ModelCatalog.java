package com.codementor.ai.internal;

import com.codementor.ai.internal.OllamaApi.ShowResponse;
import com.codementor.ai.internal.OllamaApi.TagModel;
import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Discovers installed models (MODEL_ROUTING.md §7.2): {@code /api/tags} (cached 30 s), {@code
 * /api/show} per new digest, and a real {@code /api/embed} probe for an embedding model's
 * dimension. Profiles are persisted in {@code model_profile}; models that disappear are kept with
 * {@code missing_since} so their calibration survives a re-pull.
 */
@Component
class ModelCatalog {

  private static final Logger log = LoggerFactory.getLogger(ModelCatalog.class);
  private static final Duration TAGS_TTL = Duration.ofSeconds(30);
  private static final TypeReference<List<Object>> LIST = new TypeReference<>() {};

  private final OllamaClient client;
  private final JdbcClient jdbc;
  private final JsonMapper json;
  private final Clock clock;
  private volatile List<TagModel> tags;
  private volatile Instant tagsFetchedAt = Instant.EPOCH;

  ModelCatalog(OllamaClient client, JdbcClient jdbc, JsonMapper json, Clock clock) {
    this.client = client;
    this.jdbc = jdbc;
    this.json = json;
    this.clock = clock;
  }

  /**
   * Installed model names (cached up to 30 s). Throws {@link OllamaCallException} if unreachable.
   */
  Set<String> installedNames() {
    return installedTags().stream().map(TagModel::name).collect(Collectors.toUnmodifiableSet());
  }

  boolean isInstalled(String model) {
    return installedNames().contains(model);
  }

  /** Refreshes tags, fetches {@code /api/show} for new or changed models, probes embedding dims. */
  List<ModelProfile> refresh() {
    List<TagModel> current = client.tags();
    tags = current;
    tagsFetchedAt = clock.instant();
    Map<String, ModelProfile> existing = new LinkedHashMap<>();
    loadProfiles().forEach(p -> existing.put(p.name(), p));

    for (TagModel tag : current) {
      ModelProfile known = existing.get(tag.name());
      if (known == null || !tag.digest().equals(known.digest())) {
        ShowResponse show = client.show(tag.name());
        upsertFromShow(tag, show);
      } else {
        touch(tag.name());
      }
    }
    Set<String> names = current.stream().map(TagModel::name).collect(Collectors.toSet());
    jdbc.sql(
            "UPDATE model_profile SET missing_since = COALESCE(missing_since, now()) WHERE NOT (model_name = ANY(:names))")
        .param("names", names.toArray(String[]::new))
        .update();

    for (ModelProfile p : loadProfiles()) {
      if (p.installed() && p.isEmbeddingModel() && p.verifiedEmbeddingDim() == null) {
        probeEmbeddingDimension(p.name());
      }
    }
    return profiles();
  }

  /** Profiles of installed models (refreshing if tags are stale). */
  List<ModelProfile> profiles() {
    Set<String> installed = installedNames();
    if (loadProfiles().stream().filter(ModelProfile::installed).count() != installed.size()) {
      return refresh();
    }
    return loadProfiles().stream().filter(p -> installed.contains(p.name())).toList();
  }

  /** Profiles as last persisted, without contacting Ollama (used while it's unreachable). */
  List<ModelProfile> lastKnownProfiles() {
    return loadProfiles();
  }

  Optional<ModelProfile> profile(String model) {
    return loadProfiles().stream().filter(p -> p.name().equals(model)).findFirst();
  }

  /** Embeds a short probe text and records the real vector length. */
  int probeEmbeddingDimension(String model) {
    var response = client.embed(model, List.of("dimension probe"), "0");
    int dim = response.embeddings().getFirst().length;
    jdbc.sql(
            "UPDATE model_profile SET verified_embedding_dim = :dim, updated_at = now() WHERE model_name = :m")
        .param("dim", dim)
        .param("m", model)
        .update();
    log.info("Verified embedding dimension of {}: {}", model, dim);
    return dim;
  }

  /** Records the resident size Ollama reported for a model at a context length. */
  void recordObservedResident(String model, int numCtx, long bytes) {
    jdbc.sql(
            """
            UPDATE model_profile SET observed_resident = observed_resident || jsonb_build_object(:ctx, :bytes),
              updated_at = now() WHERE model_name = :m
            """)
        .param("ctx", String.valueOf(numCtx))
        .param("bytes", bytes)
        .param("m", model)
        .update();
  }

  void invalidate() {
    tagsFetchedAt = Instant.EPOCH;
  }

  private List<TagModel> installedTags() {
    List<TagModel> cached = tags;
    if (cached == null
        || Duration.between(tagsFetchedAt, clock.instant()).compareTo(TAGS_TTL) > 0) {
      cached = client.tags();
      tags = cached;
      tagsFetchedAt = clock.instant();
    }
    return cached;
  }

  private void upsertFromShow(TagModel tag, ShowResponse show) {
    Map<String, JsonNode> info = show.modelInfo();
    String arch =
        info.containsKey("general.architecture")
            ? info.get("general.architecture").asString()
            : null;
    Integer contextLength = intSuffix(info, ".context_length");
    Integer embeddingLength = intSuffix(info, ".embedding_length");
    Integer blocks = arch == null ? null : intOf(info.get(arch + ".block_count"));
    Integer kvHeads = arch == null ? null : intOf(info.get(arch + ".attention.head_count_kv"));
    Integer headDim = arch == null ? null : intOf(info.get(arch + ".attention.key_length"));
    Integer heads = arch == null ? null : intOf(info.get(arch + ".attention.head_count"));
    if (headDim == null && embeddingLength != null && heads != null && heads > 0) {
      headDim = embeddingLength / heads;
    }
    Map<String, Object> architecture = new LinkedHashMap<>();
    architecture.put("blockCount", blocks);
    architecture.put("headCountKv", kvHeads);
    architecture.put("headDim", headDim);
    jdbc.sql(
            """
            INSERT INTO model_profile (model_name, digest, family, parameter_size, quantization, size_bytes, capabilities,
                                       context_length, embedding_length, thinking_values, architecture, last_seen_at,
                                       missing_since, updated_at)
            VALUES (:name, :digest, :family, :params, :quant, :size, :caps, :ctx, :emb, CAST(:thinking AS jsonb),
                    CAST(:arch AS jsonb), now(), NULL, now())
            ON CONFLICT (model_name) DO UPDATE SET digest = EXCLUDED.digest, family = EXCLUDED.family,
              parameter_size = EXCLUDED.parameter_size, quantization = EXCLUDED.quantization,
              size_bytes = EXCLUDED.size_bytes, capabilities = EXCLUDED.capabilities,
              context_length = EXCLUDED.context_length, embedding_length = EXCLUDED.embedding_length,
              thinking_values = EXCLUDED.thinking_values, architecture = EXCLUDED.architecture,
              verified_embedding_dim = NULL, last_seen_at = now(), missing_since = NULL, updated_at = now()
            """)
        .param("name", tag.name())
        .param("digest", tag.digest())
        .param("family", tag.family())
        .param("params", tag.parameterSize())
        .param("quant", tag.quantization())
        .param("size", tag.size())
        .param("caps", show.capabilities().toArray(String[]::new))
        .param("ctx", contextLength)
        .param("emb", embeddingLength)
        .param(
            "thinking",
            show.thinkingValues() == null ? null : json.writeValueAsString(show.thinkingValues()))
        .param("arch", json.writeValueAsString(architecture))
        .update();
  }

  private void touch(String model) {
    jdbc.sql(
            "UPDATE model_profile SET last_seen_at = now(), missing_since = NULL WHERE model_name = :m")
        .param("m", model)
        .update();
  }

  private List<ModelProfile> loadProfiles() {
    return jdbc.sql("SELECT * FROM model_profile ORDER BY model_name").query(this::map).list();
  }

  private ModelProfile map(ResultSet rs, int n) throws SQLException {
    Array caps = rs.getArray("capabilities");
    String thinking = rs.getString("thinking_values");
    JsonNode arch = json.readTree(rs.getString("architecture"));
    return new ModelProfile(
        rs.getString("model_name"),
        rs.getString("digest"),
        rs.getString("family"),
        rs.getString("parameter_size"),
        rs.getString("quantization"),
        rs.getLong("size_bytes"),
        caps == null ? List.of() : Arrays.asList((String[]) caps.getArray()),
        (Integer) rs.getObject("context_length"),
        (Integer) rs.getObject("embedding_length"),
        (Integer) rs.getObject("verified_embedding_dim"),
        thinking == null ? null : json.readValue(thinking, LIST),
        intOf(arch.get("blockCount")),
        intOf(arch.get("headCountKv")),
        intOf(arch.get("headDim")),
        rs.getTimestamp("missing_since") == null);
  }

  private static Integer intSuffix(Map<String, JsonNode> info, String suffix) {
    return info.entrySet().stream()
        .filter(e -> e.getKey().endsWith(suffix) && !e.getKey().contains("vision"))
        .map(e -> intOf(e.getValue()))
        .filter(v -> v != null)
        .findFirst()
        .orElse(null);
  }

  /** Numeric value, or the max of an array (some architectures report per-layer head counts). */
  static Integer intOf(JsonNode node) {
    if (node == null || node.isNull() || node.isMissingNode()) {
      return null;
    }
    if (node.isNumber()) {
      return node.asInt();
    }
    if (node.isArray()) {
      List<Integer> values = new ArrayList<>();
      node.forEach(v -> values.add(v.asInt()));
      return values.stream().max(Integer::compare).orElse(null);
    }
    return null;
  }
}
