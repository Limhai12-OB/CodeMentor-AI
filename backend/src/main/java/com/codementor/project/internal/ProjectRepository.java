package com.codementor.project.internal;

import com.codementor.project.ActiveJob;
import com.codementor.project.ActiveJobLookup;
import com.codementor.project.DiagnosticRecord;
import com.codementor.project.FileRecord;
import com.codementor.project.LanguageStat;
import com.codementor.project.NewProject;
import com.codementor.project.ProjectStatus;
import com.codementor.project.ProjectSummary;
import com.codementor.project.SourceType;
import com.codementor.shared.Ids;
import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.json.JsonMapper;

/** SQL access to project tables (JdbcClient; no ORM). */
@Repository
class ProjectRepository {

  /** Row of {@code project}. */
  record Row(
      UUID id,
      String name,
      ProjectStatus status,
      SourceType sourceType,
      @Nullable String sourceUrl,
      @Nullable String sourceRef,
      @Nullable String commitSha,
      @Nullable String archiveSha256,
      @Nullable String originalFilename,
      long sizeBytes,
      long diskUsageBytes,
      int fileCount,
      int sourceFileCount,
      int ignoredFileCount,
      int sensitiveFileCount,
      int binaryFileCount,
      int diagnosticFileCount,
      List<String> focusPaths,
      Instant createdAt,
      @Nullable Instant analyzedAt,
      @Nullable Instant indexedAt,
      @Nullable Instant lastOpenedAt) {}

  /** Row of {@code project_file}. */
  record FileRow(
      UUID id,
      String kind,
      String path,
      String parentPath,
      String name,
      @Nullable String language,
      @Nullable String role,
      long sizeBytes,
      @Nullable Integer childCount,
      @Nullable Integer lineCount,
      @Nullable Integer loc,
      @Nullable String sha256,
      @Nullable String encoding,
      boolean binary,
      @Nullable String ignoreReason,
      @Nullable String sensitiveReason,
      String maskedRangesJson,
      String parseStatus,
      boolean hasDiagnostics) {}

  private final JdbcClient jdbc;
  private final NamedParameterJdbcTemplate named;
  private final JsonMapper json;
  private final ObjectProvider<ActiveJobLookup> activeJobs;

  ProjectRepository(
      JdbcClient jdbc,
      NamedParameterJdbcTemplate named,
      JsonMapper json,
      ObjectProvider<ActiveJobLookup> activeJobs) {
    this.jdbc = jdbc;
    this.named = named;
    this.json = json;
    this.activeJobs = activeJobs;
  }

  void insert(NewProject p) {
    jdbc.sql(
            """
            INSERT INTO project (id, name, status, source_type, source_url, source_ref, commit_sha, archive_sha256,
                                 original_filename, focus_paths)
            VALUES (:id, :name, 'IMPORTING', :type, :url, :ref, :sha, :archive, :filename, :focus)
            """)
        .param("id", p.id())
        .param("name", p.name())
        .param("type", p.sourceType().name())
        .param("url", p.sourceUrl())
        .param("ref", p.sourceRef())
        .param("sha", p.commitSha())
        .param("archive", p.archiveSha256())
        .param("filename", p.originalFilename())
        .param("focus", p.focusPaths().toArray(String[]::new))
        .update();
  }

  Optional<Row> find(UUID id) {
    return jdbc.sql("SELECT * FROM project WHERE id = :id")
        .param("id", id)
        .query(ProjectRepository::mapRow)
        .optional();
  }

  boolean exists(UUID id) {
    return jdbc.sql("SELECT count(*) FROM project WHERE id = :id")
            .param("id", id)
            .query(Long.class)
            .single()
        > 0;
  }

  void setArchiveSha256(UUID id, String sha) {
    jdbc.sql("UPDATE project SET archive_sha256 = :sha, updated_at = now() WHERE id = :id")
        .param("sha", sha)
        .param("id", id)
        .update();
  }

  void setStatus(UUID id, ProjectStatus status) {
    jdbc.sql("UPDATE project SET status = :s, updated_at = now() WHERE id = :id")
        .param("s", status.name())
        .param("id", id)
        .update();
  }

  int delete(UUID id) {
    return jdbc.sql("DELETE FROM project WHERE id = :id").param("id", id).update();
  }

  void rename(UUID id, String name) {
    jdbc.sql("UPDATE project SET name = :n, updated_at = now() WHERE id = :id")
        .param("n", name)
        .param("id", id)
        .update();
  }

  void setFocusPaths(UUID id, List<String> focus) {
    jdbc.sql("UPDATE project SET focus_paths = :f, updated_at = now() WHERE id = :id")
        .param("f", focus.toArray(String[]::new))
        .param("id", id)
        .update();
  }

  void touchOpened(UUID id) {
    jdbc.sql("UPDATE project SET last_opened_at = now() WHERE id = :id").param("id", id).update();
  }

  long count(@Nullable ProjectStatus status) {
    return jdbc.sql("SELECT count(*) FROM project WHERE (:s::text IS NULL OR status = :s)")
        .param("s", status == null ? null : status.name())
        .query(Long.class)
        .single();
  }

  List<Row> list(@Nullable ProjectStatus status, String orderBy, int limit, int offset) {
    return jdbc.sql(
            "SELECT * FROM project WHERE (:s::text IS NULL OR status = :s) ORDER BY "
                + orderBy
                + ", id LIMIT :limit OFFSET :offset")
        .param("s", status == null ? null : status.name())
        .param("limit", limit)
        .param("offset", offset)
        .query(ProjectRepository::mapRow)
        .list();
  }

  List<Row> byArchive(String sha) {
    return jdbc.sql(
            "SELECT * FROM project WHERE archive_sha256 = :sha ORDER BY created_at DESC LIMIT 20")
        .param("sha", sha)
        .query(ProjectRepository::mapRow)
        .list();
  }

  List<Row> byGithub(String url, String sha) {
    return jdbc.sql(
            "SELECT * FROM project WHERE source_type = 'GITHUB' AND source_url = :url AND commit_sha = :sha"
                + " ORDER BY created_at DESC LIMIT 20")
        .param("url", url)
        .param("sha", sha)
        .query(ProjectRepository::mapRow)
        .list();
  }

  List<String> primaryLanguages(UUID id) {
    return jdbc.sql(
            "SELECT language FROM project_language WHERE project_id = :id ORDER BY loc DESC, file_count DESC LIMIT 3")
        .param("id", id)
        .query(String.class)
        .list();
  }

  List<LanguageStat> languages(UUID id) {
    return jdbc.sql(
            "SELECT language, file_count, loc FROM project_language WHERE project_id = :id ORDER BY loc DESC")
        .param("id", id)
        .query((rs, n) -> new LanguageStat(rs.getString(1), rs.getInt(2), rs.getInt(3)))
        .list();
  }

  ProjectSummary summary(Row r) {
    Optional<ActiveJob> job =
        Optional.ofNullable(activeJobs.getIfAvailable()).flatMap(l -> l.activeJob(r.id()));
    return new ProjectSummary(
        r.id(),
        r.name(),
        r.sourceType(),
        r.status(),
        primaryLanguages(r.id()),
        r.sizeBytes(),
        r.diskUsageBytes(),
        r.createdAt(),
        r.lastOpenedAt(),
        null,
        job.orElse(null));
  }

  // ------------------------------------------------------------------ inventory

  void replaceInventory(UUID projectId, List<FileRecord> files) {
    jdbc.sql("DELETE FROM project_file WHERE project_id = :id").param("id", projectId).update();
    List<MapSqlParameterSource> batch = new ArrayList<>(files.size());
    for (FileRecord f : files) {
      batch.add(
          new MapSqlParameterSource()
              .addValue("id", Ids.newId())
              .addValue("project", projectId)
              .addValue("kind", f.kind().name())
              .addValue("path", f.path())
              .addValue("parent", parent(f.path()))
              .addValue("name", f.path().substring(f.path().lastIndexOf('/') + 1))
              .addValue("ext", f.extension())
              .addValue("lang", f.language())
              .addValue("role", f.role())
              .addValue("size", f.sizeBytes())
              .addValue("children", f.childCount())
              .addValue("lines", f.lineCount())
              .addValue("loc", f.loc())
              .addValue("sha", f.sha256())
              .addValue("enc", f.encoding())
              .addValue("binary", f.binary())
              .addValue("ignore", f.ignoreReason())
              .addValue("sensitive", f.sensitiveReason())
              .addValue("masked", json.writeValueAsString(f.maskedRanges())));
    }
    for (int i = 0; i < batch.size(); i += 1000) {
      named.batchUpdate(
          """
          INSERT INTO project_file (id, project_id, kind, path, parent_path, name, extension, language, role, size_bytes,
                                    child_count, line_count, loc, sha256, encoding, is_binary, ignore_reason,
                                    sensitive_reason, masked_ranges)
          VALUES (:id, :project, :kind, :path, :parent, :name, :ext, :lang, :role, :size, :children, :lines, :loc, :sha,
                  :enc, :binary, :ignore, :sensitive, CAST(:masked AS jsonb))
          """,
          batch.subList(i, Math.min(i + 1000, batch.size())).toArray(MapSqlParameterSource[]::new));
    }
  }

  void replaceLanguages(UUID projectId, List<LanguageStat> languages) {
    jdbc.sql("DELETE FROM project_language WHERE project_id = :id").param("id", projectId).update();
    for (LanguageStat l : languages) {
      jdbc.sql(
              "INSERT INTO project_language (project_id, language, file_count, loc) VALUES (:p, :l, :f, :loc)")
          .param("p", projectId)
          .param("l", l.language())
          .param("f", l.fileCount())
          .param("loc", l.loc())
          .update();
    }
  }

  void replaceDiagnostics(
      UUID projectId, UUID jobId, String stage, List<DiagnosticRecord> diagnostics, boolean clear) {
    if (clear) {
      jdbc.sql("DELETE FROM processing_diagnostic WHERE project_id = :p AND stage = :s")
          .param("p", projectId)
          .param("s", stage)
          .update();
    }
    Map<String, UUID> fileIds = new HashMap<>();
    for (DiagnosticRecord d : diagnostics) {
      UUID fileId = null;
      if (d.filePath() != null) {
        fileId =
            fileIds.computeIfAbsent(
                d.filePath(),
                path ->
                    jdbc.sql("SELECT id FROM project_file WHERE project_id = :p AND path = :path")
                        .param("p", projectId)
                        .param("path", path)
                        .query(UUID.class)
                        .optional()
                        .orElse(null));
      }
      jdbc.sql(
              """
              INSERT INTO processing_diagnostic (id, project_id, job_id, file_id, stage, severity, code, message, line)
              VALUES (:id, :p, :job, :file, :stage, :sev, :code, :msg, :line)
              """)
          .param("id", Ids.newId())
          .param("p", projectId)
          .param("job", jobId)
          .param("file", fileId)
          .param("stage", d.stage())
          .param("sev", d.severity())
          .param("code", d.code())
          .param(
              "msg",
              d.message().length() > 500 ? d.message().substring(0, 497) + "..." : d.message())
          .param("line", d.line())
          .update();
    }
  }

  void updateCounters(UUID projectId, long sizeBytes, long diskUsage) {
    jdbc.sql(
            """
            UPDATE project p SET
              size_bytes = :size, disk_usage_bytes = :disk,
              file_count = (SELECT count(*) FROM project_file f WHERE f.project_id = p.id AND f.kind = 'FILE'),
              source_file_count = (SELECT count(*) FROM project_file f WHERE f.project_id = p.id AND f.kind = 'FILE'
                                     AND f.role IN ('SOURCE', 'TEST') AND NOT f.is_ignored AND NOT f.is_sensitive),
              ignored_file_count = (SELECT count(*) FROM project_file f WHERE f.project_id = p.id AND f.kind = 'FILE' AND f.is_ignored),
              sensitive_file_count = (SELECT count(*) FROM project_file f WHERE f.project_id = p.id AND f.is_sensitive),
              binary_file_count = (SELECT count(*) FROM project_file f WHERE f.project_id = p.id AND f.is_binary),
              diagnostic_file_count = (SELECT count(DISTINCT d.file_id) FROM processing_diagnostic d
                                         WHERE d.project_id = p.id AND d.file_id IS NOT NULL AND d.severity <> 'INFO'),
              updated_at = now()
            WHERE id = :id
            """)
        .param("size", sizeBytes)
        .param("disk", diskUsage)
        .param("id", projectId)
        .update();
  }

  // ------------------------------------------------------------------ analysis support

  private static final tools.jackson.core.type.TypeReference<
          List<com.codementor.security.MaskedRange>>
      RANGES = new tools.jackson.core.type.TypeReference<>() {};

  List<com.codementor.project.InventoryFile> inventory(UUID projectId) {
    return jdbc.sql(
            """
            SELECT id, path, language, role, size_bytes, loc, line_count, sha256, encoding, is_binary, ignore_reason, sensitive_reason,
                   masked_ranges::text AS masked, parse_status
            FROM project_file WHERE project_id = :p AND kind = 'FILE' ORDER BY path
            """)
        .param("p", projectId)
        .query((rs, n) ->
            new com.codementor.project.InventoryFile(
                rs.getObject("id", UUID.class),
                rs.getString("path"),
                rs.getString("language"),
                rs.getString("role"),
                rs.getLong("size_bytes"),
                (Integer) rs.getObject("loc"),
                (Integer) rs.getObject("line_count"),
                rs.getString("sha256"),
                rs.getString("encoding"),
                rs.getBoolean("is_binary"),
                rs.getString("ignore_reason"),
                rs.getString("sensitive_reason"),
                json.readValue(rs.getString("masked"), RANGES),
                rs.getString("parse_status")))
        .list();
  }

  void setParseStatus(Map<UUID, String> statusByFile, String analyzerVersion) {
    List<MapSqlParameterSource> batch = new ArrayList<>();
    statusByFile.forEach((id, status) ->
        batch.add(
            new MapSqlParameterSource()
                .addValue("id", id)
                .addValue("s", status)
                .addValue("v", analyzerVersion)));
    if (!batch.isEmpty()) {
      named.batchUpdate(
          "UPDATE project_file SET parse_status = :s, analyzer_version = :v, updated_at = now() WHERE id = :id",
          batch.toArray(MapSqlParameterSource[]::new));
    }
  }

  void markAnalyzed(UUID projectId, String analysisVersion, long diskUsage) {
    jdbc.sql(
            "UPDATE project SET analyzed_at = now(), analysis_version = :v, disk_usage_bytes = :d, updated_at = now() WHERE id = :id")
        .param("v", analysisVersion)
        .param("d", diskUsage)
        .param("id", projectId)
        .update();
    jdbc.sql(
            """
            UPDATE project p SET diagnostic_file_count = (SELECT count(DISTINCT d.file_id) FROM processing_diagnostic d
              WHERE d.project_id = p.id AND d.file_id IS NOT NULL AND d.severity <> 'INFO') WHERE id = :id
            """)
        .param("id", projectId)
        .update();
  }

  // ------------------------------------------------------------------ files

  private static final String FILE_COLUMNS =
      """
      f.id, f.kind, f.path, f.parent_path, f.name, f.language, f.role, f.size_bytes, f.child_count, f.line_count, f.loc,
      f.sha256, f.encoding, f.is_binary, f.ignore_reason, f.sensitive_reason, f.masked_ranges::text AS masked,
      f.parse_status,
      EXISTS (SELECT 1 FROM processing_diagnostic d WHERE d.file_id = f.id AND d.severity <> 'INFO') AS has_diag
      """;

  Optional<FileRow> file(UUID projectId, String path) {
    return jdbc.sql(
            "SELECT "
                + FILE_COLUMNS
                + " FROM project_file f WHERE f.project_id = :p AND f.path = :path")
        .param("p", projectId)
        .param("path", path)
        .query(ProjectRepository::mapFile)
        .optional();
  }

  boolean fileExists(UUID projectId, String path) {
    return jdbc.sql("SELECT count(*) FROM project_file WHERE project_id = :p AND path = :path")
            .param("p", projectId)
            .param("path", path)
            .query(Long.class)
            .single()
        > 0;
  }

  List<FileRow> children(UUID projectId, String parentPath, int limit, int offset) {
    return jdbc.sql(
            "SELECT "
                + FILE_COLUMNS
                + " FROM project_file f WHERE f.project_id = :p AND f.parent_path = :parent"
                + " ORDER BY (f.kind = 'DIR') DESC, lower(f.name), f.name LIMIT :limit OFFSET :offset")
        .param("p", projectId)
        .param("parent", parentPath)
        .param("limit", limit)
        .param("offset", offset)
        .query(ProjectRepository::mapFile)
        .list();
  }

  List<String> paths(UUID projectId, int limit) {
    return jdbc.sql(
            "SELECT path FROM project_file WHERE project_id = :p AND kind = 'FILE' ORDER BY path LIMIT :l")
        .param("p", projectId)
        .param("l", limit)
        .query(String.class)
        .list();
  }

  List<ProjectWeb.Diagnostic> fileDiagnostics(UUID fileId) {
    return jdbc.sql(
            "SELECT severity, code, message, line FROM processing_diagnostic WHERE file_id = :f ORDER BY created_at LIMIT 100")
        .param("f", fileId)
        .query((rs, n) ->
            new ProjectWeb.Diagnostic(
                rs.getString(1), rs.getString(2), rs.getString(3), (Integer) rs.getObject(4)))
        .list();
  }

  private static String parent(String path) {
    int i = path.lastIndexOf('/');
    return i < 0 ? "" : path.substring(0, i);
  }

  private static Row mapRow(ResultSet rs, int n) throws SQLException {
    Array focus = rs.getArray("focus_paths");
    return new Row(
        rs.getObject("id", UUID.class),
        rs.getString("name"),
        ProjectStatus.valueOf(rs.getString("status")),
        SourceType.valueOf(rs.getString("source_type")),
        rs.getString("source_url"),
        rs.getString("source_ref"),
        rs.getString("commit_sha"),
        rs.getString("archive_sha256"),
        rs.getString("original_filename"),
        rs.getLong("size_bytes"),
        rs.getLong("disk_usage_bytes"),
        rs.getInt("file_count"),
        rs.getInt("source_file_count"),
        rs.getInt("ignored_file_count"),
        rs.getInt("sensitive_file_count"),
        rs.getInt("binary_file_count"),
        rs.getInt("diagnostic_file_count"),
        focus == null ? List.of() : Arrays.asList((String[]) focus.getArray()),
        instant(rs.getTimestamp("created_at")),
        instant(rs.getTimestamp("analyzed_at")),
        instant(rs.getTimestamp("indexed_at")),
        instant(rs.getTimestamp("last_opened_at")));
  }

  private static FileRow mapFile(ResultSet rs, int n) throws SQLException {
    return new FileRow(
        rs.getObject("id", UUID.class),
        rs.getString("kind"),
        rs.getString("path"),
        rs.getString("parent_path"),
        rs.getString("name"),
        rs.getString("language"),
        rs.getString("role"),
        rs.getLong("size_bytes"),
        (Integer) rs.getObject("child_count"),
        (Integer) rs.getObject("line_count"),
        (Integer) rs.getObject("loc"),
        rs.getString("sha256"),
        rs.getString("encoding"),
        rs.getBoolean("is_binary"),
        rs.getString("ignore_reason"),
        rs.getString("sensitive_reason"),
        rs.getString("masked"),
        rs.getString("parse_status"),
        rs.getBoolean("has_diag"));
  }

  private static Instant instant(Timestamp t) {
    return t == null ? null : t.toInstant();
  }
}
