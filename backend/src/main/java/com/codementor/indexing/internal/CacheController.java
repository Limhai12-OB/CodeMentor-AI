package com.codementor.indexing.internal;

import com.codementor.shared.ApiException;
import com.codementor.shared.ApiPaths;
import com.codementor.shared.ErrorCode;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Settings › Privacy: the reuse caches (SCREEN_SPECIFICATION S9a, FR-140). Embeddings and analyser
 * output are cached by content hash so re-imports and re-indexing skip work. Clearing them is safe:
 * project indexes keep their own vectors, and a later re-index simply recomputes.
 */
@RestController
@Tag(name = "System")
@RequestMapping(ApiPaths.V1 + "/system/caches")
class CacheController {

  @Schema(name = "CacheUsage")
  record CacheUsage(
      long embeddingEntries, long embeddingBytes, long analysisEntries, long analysisBytes) {}

  @Schema(name = "ClearCachesInput")
  record ClearCachesInput(@Nullable Boolean confirm) {}

  private final JdbcClient jdbc;

  CacheController(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @GetMapping
  @Operation(operationId = "getCaches", summary = "Size of the embedding and analysis caches")
  CacheUsage usage() {
    return jdbc.sql(
            """
            SELECT (SELECT count(*) FROM embedding_cache) AS ec,
                   (SELECT coalesce(sum(pg_column_size(e.*)), 0) FROM embedding_cache e) AS eb,
                   (SELECT count(*) FROM file_analysis_cache) AS ac,
                   (SELECT coalesce(sum(pg_column_size(a.*)), 0) FROM file_analysis_cache a) AS ab
            """)
        .query((rs, n) ->
            new CacheUsage(rs.getLong("ec"), rs.getLong("eb"), rs.getLong("ac"), rs.getLong("ab")))
        .single();
  }

  @PostMapping("/clear")
  @Transactional
  @Operation(
      operationId = "clearCaches",
      summary =
          "Clear the embedding and analysis caches (409 CONFIRMATION_REQUIRED without confirm)")
  CacheUsage clear(@RequestBody(required = false) @Nullable ClearCachesInput input) {
    if (input == null || !Boolean.TRUE.equals(input.confirm())) {
      throw new ApiException(
          ErrorCode.CONFIRMATION_REQUIRED,
          "Confirm to clear the caches.",
          "Your projects and their indexes stay; the next re-index recomputes what it needs.",
          Map.of());
    }
    jdbc.sql("DELETE FROM embedding_cache").update();
    jdbc.sql("DELETE FROM file_analysis_cache").update();
    return usage();
  }
}
