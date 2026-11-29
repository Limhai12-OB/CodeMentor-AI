package com.codementor.indexing.internal;

import com.codementor.indexing.internal.Chunker.Draft;
import com.codementor.shared.Ids;
import java.sql.Array;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/** Index versions, chunks, embeddings and the embedding cache (DATABASE_DESIGN.md §5). */
@Repository
class IndexRepository {

  /** An index version as the services need it. */
  record Version(
      UUID id,
      UUID projectId,
      String status,
      @Nullable String model,
      @Nullable String digest,
      @Nullable Integer dim,
      int chunkCount,
      int embeddedCount,
      @Nullable Instant completedAt) {}

  /** A chunk still waiting for its embedding. */
  record PendingChunk(UUID id, String sha256, String header, String content) {}

  /** Per-file outcome of chunking. */
  record FileState(UUID fileId, String sha256, String status, int chunkCount) {}

  private final JdbcClient jdbc;
  private final NamedParameterJdbcTemplate named;

  IndexRepository(JdbcClient jdbc, NamedParameterJdbcTemplate named) {
    this.jdbc = jdbc;
    this.named = named;
  }

  // ------------------------------------------------------------------ versions

  /**
   * Starts a new BUILDING version. An older unfinished build of the project is abandoned (FAILED):
   * only one build runs at a time (partial unique index).
   */
  @Transactional
  UUID createVersion(UUID projectId, String chunkerVersion, String analysisVersion) {
    jdbc.sql(
            "UPDATE index_version SET status = 'FAILED', error_code = 'SUPERSEDED_BUILD', completed_at = now()"
                + " WHERE project_id = :p AND status = 'BUILDING'")
        .param("p", projectId)
        .update();
    UUID id = Ids.newId();
    jdbc.sql(
            """
            INSERT INTO index_version (id, project_id, status, chunker_version, analysis_version)
            VALUES (:id, :p, 'BUILDING', :cv, :av)
            """)
        .param("id", id)
        .param("p", projectId)
        .param("cv", chunkerVersion)
        .param("av", analysisVersion)
        .update();
    return id;
  }

  Optional<Version> version(UUID versionId) {
    return jdbc.sql(VERSION_SQL + " WHERE id = :id")
        .param("id", versionId)
        .query(this::toVersion)
        .optional();
  }

  /**
   * The version search reads: the active one, else the newest build (keyword-first availability).
   */
  Optional<Version> searchable(UUID projectId) {
    return jdbc.sql(
            VERSION_SQL
                + """
                 WHERE id = coalesce(
                   (SELECT active_index_version_id FROM project WHERE id = :p),
                   (SELECT v.id FROM index_version v WHERE v.project_id = :p AND v.status = 'BUILDING'
                      AND v.chunk_count > 0 ORDER BY v.created_at DESC LIMIT 1))
                """)
        .param("p", projectId)
        .query(this::toVersion)
        .optional();
  }

  Optional<Version> latest(UUID projectId) {
    return jdbc.sql(VERSION_SQL + " WHERE project_id = :p ORDER BY created_at DESC LIMIT 1")
        .param("p", projectId)
        .query(this::toVersion)
        .optional();
  }

  void setModel(UUID versionId, String model, @Nullable String digest, int dim) {
    jdbc.sql(
            "UPDATE index_version SET embedding_model = :m, embedding_model_digest = :d, embedding_dim = :dim WHERE id = :id")
        .param("m", model)
        .param("d", digest)
        .param("dim", dim)
        .param("id", versionId)
        .update();
  }

  /** Drops the vectors of a build whose embedding model changed before it finished. */
  @Transactional
  void resetEmbeddings(UUID versionId) {
    jdbc.sql("DELETE FROM chunk_embedding WHERE index_version_id = :v")
        .param("v", versionId)
        .update();
    jdbc.sql("UPDATE index_version SET embedded_count = 0 WHERE id = :v")
        .param("v", versionId)
        .update();
    jdbc.sql(
            "UPDATE file_index_state SET status = 'CHUNKED' WHERE index_version_id = :v AND status = 'EMBEDDED'")
        .param("v", versionId)
        .update();
  }

  void fail(UUID versionId, String errorCode) {
    jdbc.sql(
            "UPDATE index_version SET status = 'FAILED', error_code = :c, completed_at = now() WHERE id = :id AND status = 'BUILDING'")
        .param("c", errorCode)
        .param("id", versionId)
        .update();
  }

  /**
   * Atomic swap (FR-039): the version becomes READY and active, the previous active version becomes
   * SUPERSEDED, in one transaction. Superseded and failed versions are then deleted (cascades to
   * chunks and embeddings). Returns false if the version is no longer BUILDING.
   */
  @Transactional
  boolean activate(UUID versionId) {
    Version v = version(versionId).orElse(null);
    if (v == null || !v.status().equals("BUILDING")) return false;
    jdbc.sql(
            """
            UPDATE index_version SET status = 'SUPERSEDED', completed_at = coalesce(completed_at, now())
            WHERE project_id = :p AND id <> :v AND status IN ('READY', 'STALE')
            """)
        .param("p", v.projectId())
        .param("v", versionId)
        .update();
    jdbc.sql("UPDATE index_version SET status = 'READY', completed_at = now() WHERE id = :v")
        .param("v", versionId)
        .update();
    jdbc.sql("UPDATE project SET active_index_version_id = :v WHERE id = :p")
        .param("v", versionId)
        .param("p", v.projectId())
        .update();
    jdbc.sql(
            "UPDATE file_index_state SET status = 'EMBEDDED', updated_at = now() WHERE index_version_id = :v AND status = 'CHUNKED'")
        .param("v", versionId)
        .update();
    return true;
  }

  /** Deletes superseded/failed versions of a project (after a swap). */
  int deleteObsolete(UUID projectId) {
    return jdbc.sql(
            "DELETE FROM index_version WHERE project_id = :p AND status IN ('SUPERSEDED', 'FAILED')")
        .param("p", projectId)
        .update();
  }

  /** READY versions built with another embedding model become STALE (still searchable). */
  int markStale(String currentModel) {
    return jdbc.sql(
            "UPDATE index_version SET status = 'STALE' WHERE status = 'READY' AND embedding_model <> :m")
        .param("m", currentModel)
        .update();
  }

  // ------------------------------------------------------------------ chunks

  @Transactional
  void insertChunks(
      UUID projectId, UUID versionId, Map<UUID, List<Draft>> byFile, List<FileState> states) {
    List<SqlParameterSource> rows = new ArrayList<>();
    for (Map.Entry<UUID, List<Draft>> e : byFile.entrySet()) {
      for (Draft d : e.getValue()) {
        rows.add(
            new MapSqlParameterSource()
                .addValue("id", Ids.newId())
                .addValue("p", projectId)
                .addValue("v", versionId)
                .addValue("f", e.getKey())
                .addValue("s", d.symbolId())
                .addValue("ps", d.parentSymbolId())
                .addValue("kind", d.kind())
                .addValue("lang", d.language())
                .addValue("sl", d.startLine())
                .addValue("el", d.endLine())
                .addValue("part", d.part())
                .addValue("parts", d.parts())
                .addValue("header", d.header())
                .addValue("content", d.content())
                .addValue("sha", d.contentSha256())
                .addValue("tokens", d.tokenEstimate())
                .addValue("roles", d.roles().toArray(String[]::new))
                .addValue("related", d.related().toArray(UUID[]::new))
                .addValue("a", d.searchA())
                .addValue("b", d.searchB())
                .addValue("c", d.searchC())
                .addValue("d", d.searchD()));
      }
    }
    for (int i = 0; i < rows.size(); i += 500) {
      named.batchUpdate(
          """
          INSERT INTO chunk (id, project_id, index_version_id, file_id, symbol_id, parent_symbol_id, kind, language,
                             start_line, end_line, part, parts, header, content, content_sha256, token_estimate,
                             roles, related_symbol_ids, search_a, search_b, search_c, search_d)
          VALUES (:id, :p, :v, :f, :s, :ps, :kind, :lang, :sl, :el, :part, :parts, :header, :content, :sha, :tokens,
                  :roles, :related, :a, :b, :c, :d)
          """,
          rows.subList(i, Math.min(rows.size(), i + 500)).toArray(SqlParameterSource[]::new));
    }
    named.batchUpdate(
        """
        INSERT INTO file_index_state (index_version_id, file_id, content_sha256, status, chunk_count)
        VALUES (:v, :f, :sha, :status, :n)
        """,
        states.stream()
            .map(s ->
                new MapSqlParameterSource()
                    .addValue("v", versionId)
                    .addValue("f", s.fileId())
                    .addValue("sha", s.sha256())
                    .addValue("status", s.status())
                    .addValue("n", s.chunkCount()))
            .toArray(SqlParameterSource[]::new));
    jdbc.sql(
            "UPDATE index_version SET chunk_count = (SELECT count(*) FROM chunk WHERE index_version_id = :v) WHERE id = :v")
        .param("v", versionId)
        .update();
  }

  // ------------------------------------------------------------------ embeddings

  /** Chunks of the version without an embedding (resumable: pending = no row). */
  List<PendingChunk> pending(UUID versionId, int limit) {
    return jdbc.sql(
            """
            SELECT c.id, c.content_sha256, c.header, c.content FROM chunk c
            WHERE c.index_version_id = :v AND NOT EXISTS (SELECT 1 FROM chunk_embedding e WHERE e.chunk_id = c.id)
            ORDER BY c.file_id, c.start_line, c.id LIMIT :n
            """)
        .param("v", versionId)
        .param("n", limit)
        .query((rs, n) ->
            new PendingChunk(
                rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getString(4)))
        .list();
  }

  /** Cached vectors for these hashes; entries from another model digest are ignored. */
  Map<String, float[]> cached(List<String> shas, String model, @Nullable String digest, int dim) {
    Map<String, float[]> out = new HashMap<>();
    if (shas.isEmpty()) return out;
    jdbc.sql(
            """
            SELECT content_sha256, embedding::text FROM embedding_cache
            WHERE model = :m AND dim = :dim AND content_sha256 = ANY(:shas)
              AND (model_digest IS NOT DISTINCT FROM :d)
            """)
        .param("m", model)
        .param("dim", dim)
        .param("shas", shas.toArray(String[]::new))
        .param("d", digest)
        .query((rs, n) -> out.put(rs.getString(1), Vectors.parse(rs.getString(2))))
        .list();
    if (!out.isEmpty()) {
      jdbc.sql(
              "UPDATE embedding_cache SET last_used_at = now() WHERE model = :m AND content_sha256 = ANY(:shas)")
          .param("m", model)
          .param("shas", out.keySet().toArray(String[]::new))
          .update();
    }
    return out;
  }

  /** Stores vectors for chunks (idempotent per chunk) and fills the cache for fresh ones. */
  @Transactional
  void storeEmbeddings(
      UUID projectId,
      UUID versionId,
      String model,
      @Nullable String digest,
      int dim,
      List<PendingChunk> chunks,
      List<float[]> vectors,
      Map<String, float[]> fresh) {
    List<SqlParameterSource> rows = new ArrayList<>();
    for (int i = 0; i < chunks.size(); i++) {
      rows.add(
          new MapSqlParameterSource()
              .addValue("c", chunks.get(i).id())
              .addValue("p", projectId)
              .addValue("v", versionId)
              .addValue("m", model)
              .addValue("dim", dim)
              .addValue("e", Vectors.literal(vectors.get(i))));
    }
    named.batchUpdate(
        """
        INSERT INTO chunk_embedding (chunk_id, project_id, index_version_id, model, dim, embedding)
        VALUES (:c, :p, :v, :m, :dim, CAST(:e AS vector)) ON CONFLICT (chunk_id) DO NOTHING
        """,
        rows.toArray(SqlParameterSource[]::new));
    named.batchUpdate(
        """
        INSERT INTO embedding_cache (content_sha256, model, model_digest, dim, embedding)
        VALUES (:sha, :m, :d, :dim, CAST(:e AS vector))
        ON CONFLICT (content_sha256, model) DO UPDATE
          SET model_digest = EXCLUDED.model_digest, dim = EXCLUDED.dim, embedding = EXCLUDED.embedding, last_used_at = now()
        """,
        fresh.entrySet().stream()
            .map(e ->
                new MapSqlParameterSource()
                    .addValue("sha", e.getKey())
                    .addValue("m", model)
                    .addValue("d", digest)
                    .addValue("dim", dim)
                    .addValue("e", Vectors.literal(e.getValue())))
            .toArray(SqlParameterSource[]::new));
    jdbc.sql(
            "UPDATE index_version SET embedded_count = (SELECT count(*) FROM chunk_embedding WHERE index_version_id = :v) WHERE id = :v")
        .param("v", versionId)
        .update();
  }

  /**
   * Removes cache entries no remaining chunk references (NFR-033: a deleted project leaves no
   * derived content behind), plus analysis-cache entries for content no project file has.
   */
  void purgeUnreferencedCaches() {
    jdbc.sql(
            "DELETE FROM embedding_cache e WHERE NOT EXISTS (SELECT 1 FROM chunk c WHERE c.content_sha256 = e.content_sha256)")
        .update();
    jdbc.sql(
            "DELETE FROM file_analysis_cache a WHERE NOT EXISTS (SELECT 1 FROM project_file f WHERE f.sha256 = a.content_sha256)")
        .update();
  }

  // ------------------------------------------------------------------ status

  record Counts(int indexedFiles, int ignoredFiles, int sensitiveFiles) {}

  Counts fileCounts(UUID projectId, @Nullable UUID versionId) {
    return jdbc.sql(
            """
            SELECT (SELECT count(*) FROM file_index_state s WHERE s.index_version_id = :v AND s.chunk_count > 0),
                   count(*) FILTER (WHERE f.ignore_reason IS NOT NULL),
                   count(*) FILTER (WHERE f.sensitive_reason IS NOT NULL)
            FROM project_file f WHERE f.project_id = :p AND f.kind = 'FILE'
            """)
        .param("p", projectId)
        .param("v", versionId)
        .query((rs, n) -> new Counts(rs.getInt(1), rs.getInt(2), rs.getInt(3)))
        .single();
  }

  private static final String VERSION_SQL =
      "SELECT id, project_id, status, embedding_model, embedding_model_digest, embedding_dim, chunk_count, embedded_count,"
          + " completed_at FROM index_version";

  private Version toVersion(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
    Timestamp completed = rs.getTimestamp("completed_at");
    return new Version(
        rs.getObject("id", UUID.class),
        rs.getObject("project_id", UUID.class),
        rs.getString("status"),
        rs.getString("embedding_model"),
        rs.getString("embedding_model_digest"),
        (Integer) rs.getObject("embedding_dim"),
        rs.getInt("chunk_count"),
        rs.getInt("embedded_count"),
        completed == null ? null : completed.toInstant());
  }

  static List<String> strings(@Nullable Array a) throws java.sql.SQLException {
    return a == null ? List.of() : List.of((String[]) a.getArray());
  }
}
