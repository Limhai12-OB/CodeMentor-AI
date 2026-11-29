package com.codementor.grounding.internal;

import com.codementor.grounding.AnchorRef;
import com.codementor.grounding.AnchorValidator;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

@Service
class DefaultAnchorValidator implements AnchorValidator {

  private final JdbcClient jdbc;

  DefaultAnchorValidator(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  private record FileRow(
      UUID id, String path, @Nullable Integer lines, boolean sensitive, boolean ignored) {}

  @Override
  public Result validate(UUID projectId, AnchorRef a) {
    if (a.fileId() == null && (a.path() == null || a.path().isBlank()))
      return Result.invalid("no file");
    FileRow f =
        jdbc.sql(
                """
                SELECT id, path, coalesce(line_count, loc) AS lines, sensitive_reason IS NOT NULL AS sensitive, ignore_reason IS NOT NULL AS ignored
                FROM project_file WHERE project_id = :p AND kind = 'FILE' AND (id = :id OR path = :path)
                LIMIT 1
                """)
            .param("p", projectId)
            .param("id", a.fileId())
            .param("path", a.path())
            .query((rs, n) ->
                new FileRow(
                    rs.getObject("id", UUID.class),
                    rs.getString("path"),
                    (Integer) rs.getObject("lines"),
                    rs.getBoolean("sensitive"),
                    rs.getBoolean("ignored")))
            .optional()
            .orElse(null);
    if (f == null) return Result.invalid("file not in project");
    if (f.sensitive()) return Result.invalid("sensitive file");
    if (f.ignored()) return Result.invalid("ignored file");
    if (a.startLine() < 1 || a.endLine() < a.startLine())
      return Result.invalid("invalid line range");
    if (f.lines() != null && a.endLine() > f.lines())
      return Result.invalid("range beyond end of file");
    UUID symbolId = null;
    if (a.symbolQualifiedName() != null && !a.symbolQualifiedName().isBlank()) {
      symbolId =
          jdbc.sql(
                  "SELECT id FROM symbol WHERE project_id = :p AND file_id = :f AND qualified_name = :q LIMIT 1")
              .param("p", projectId)
              .param("f", f.id())
              .param("q", a.symbolQualifiedName())
              .query(UUID.class)
              .optional()
              .orElse(null);
      if (symbolId == null) return Result.invalid("symbol not in file");
    }
    return new Result(true, f.id(), f.path(), symbolId, a.startLine(), a.endLine(), null);
  }
}
