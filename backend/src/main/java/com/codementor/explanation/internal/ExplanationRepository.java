package com.codementor.explanation.internal;

import com.codementor.explanation.internal.ExplanationWeb.CitationRef;
import com.codementor.explanation.internal.ExplanationWeb.EvidenceRef;
import com.codementor.explanation.internal.ExplanationWeb.RelatedCode;
import com.codementor.shared.Ids;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** The explanation cache (DATABASE_DESIGN.md §6.1). */
@Repository
class ExplanationRepository {

  /** A stored explanation or narrative. */
  record Row(
      UUID id,
      String kind,
      String targetType,
      String targetKey,
      String depth,
      String contentSha256,
      String model,
      String promptTemplate,
      int promptVersion,
      String bodyMd,
      List<CitationRef> citations,
      List<EvidenceRef> evidence,
      List<RelatedCode> related,
      boolean limitedEvidence,
      boolean stopped,
      boolean fallbackUsed,
      Instant createdAt) {}

  /** What a finished generation stores. */
  record NewRow(
      UUID projectId,
      String kind,
      String targetType,
      String targetKey,
      @Nullable UUID fileId,
      @Nullable UUID symbolId,
      @Nullable Integer startLine,
      @Nullable Integer endLine,
      String depth,
      String contentSha256,
      String model,
      String promptTemplate,
      int promptVersion,
      String bodyMd,
      List<CitationRef> citations,
      List<EvidenceRef> evidence,
      List<RelatedCode> related,
      boolean limitedEvidence,
      boolean stopped,
      boolean fallbackUsed) {}

  static final int MAX_BODY = 30_000;
  private static final String COLUMNS =
      "id, kind, target_type, target_key, depth, content_sha256, model, prompt_template, prompt_version, body_md,"
          + " citations::text AS c, evidence::text AS e, related::text AS r, limited_evidence, stopped, fallback_used, created_at";

  private final JdbcClient jdbc;
  private final JsonMapper json;

  ExplanationRepository(JdbcClient jdbc, JsonMapper json) {
    this.jdbc = jdbc;
    this.json = json;
  }

  /** The newest complete (not stopped) entry for a target and depth, or empty. */
  Optional<Row> latest(UUID projectId, String kind, String targetKey, String depth) {
    return jdbc.sql(
            "SELECT "
                + COLUMNS
                + " FROM explanation WHERE project_id = :p AND kind = :k AND target_key = :t AND depth = :d"
                + " AND NOT stopped ORDER BY created_at DESC LIMIT 1")
        .param("p", projectId)
        .param("k", kind)
        .param("t", targetKey)
        .param("d", depth)
        .query(this::row)
        .optional();
  }

  Optional<Row> find(UUID projectId, UUID id) {
    return jdbc.sql("SELECT " + COLUMNS + " FROM explanation WHERE project_id = :p AND id = :id")
        .param("p", projectId)
        .param("id", id)
        .query(this::row)
        .optional();
  }

  void touch(UUID id) {
    jdbc.sql("UPDATE explanation SET last_served_at = now() WHERE id = :id")
        .param("id", id)
        .update();
  }

  /** Inserts, or replaces the entry with the same cache key (a regeneration); returns its id. */
  UUID upsert(NewRow r) {
    String body = r.bodyMd().length() > MAX_BODY ? r.bodyMd().substring(0, MAX_BODY) : r.bodyMd();
    return jdbc.sql(
            """
            INSERT INTO explanation (id, project_id, kind, target_type, target_key, file_id, symbol_id, start_line, end_line,
                                     depth, content_sha256, model, prompt_template, prompt_version, body_md,
                                     citations, evidence, related, limited_evidence, stopped, fallback_used)
            VALUES (:id, :p, :kind, :tt, :tk, :f, :s, :sl, :el, :d, :sha, :m, :pt, :pv, :b,
                    :c::jsonb, :e::jsonb, :r::jsonb, :le, :st, :fb)
            ON CONFLICT (project_id, target_key, content_sha256, depth, model, prompt_version) DO UPDATE SET
              body_md = EXCLUDED.body_md, citations = EXCLUDED.citations, evidence = EXCLUDED.evidence,
              related = EXCLUDED.related, limited_evidence = EXCLUDED.limited_evidence, stopped = EXCLUDED.stopped,
              fallback_used = EXCLUDED.fallback_used, kind = EXCLUDED.kind, created_at = now(), last_served_at = now()
            RETURNING id
            """)
        .param("id", Ids.newId())
        .param("p", r.projectId())
        .param("kind", r.kind())
        .param("tt", r.targetType())
        .param("tk", r.targetKey())
        .param("f", r.fileId())
        .param("s", r.symbolId())
        .param("sl", r.startLine())
        .param("el", r.endLine())
        .param("d", r.depth())
        .param("sha", r.contentSha256())
        .param("m", r.model())
        .param("pt", r.promptTemplate())
        .param("pv", r.promptVersion())
        .param("b", body)
        .param("c", json.writeValueAsString(r.citations()))
        .param("e", json.writeValueAsString(r.evidence()))
        .param("r", json.writeValueAsString(r.related()))
        .param("le", r.limitedEvidence())
        .param("st", r.stopped())
        .param("fb", r.fallbackUsed())
        .query(UUID.class)
        .single();
  }

  private Row row(ResultSet rs, int n) throws SQLException {
    return new Row(
        rs.getObject("id", UUID.class),
        rs.getString("kind"),
        rs.getString("target_type"),
        rs.getString("target_key"),
        rs.getString("depth"),
        rs.getString("content_sha256"),
        rs.getString("model"),
        rs.getString("prompt_template"),
        rs.getInt("prompt_version"),
        rs.getString("body_md"),
        json.readValue(rs.getString("c"), new TypeReference<List<CitationRef>>() {}),
        json.readValue(rs.getString("e"), new TypeReference<List<EvidenceRef>>() {}),
        json.readValue(rs.getString("r"), new TypeReference<List<RelatedCode>>() {}),
        rs.getBoolean("limited_evidence"),
        rs.getBoolean("stopped"),
        rs.getBoolean("fallback_used"),
        rs.getTimestamp("created_at").toInstant());
  }
}
