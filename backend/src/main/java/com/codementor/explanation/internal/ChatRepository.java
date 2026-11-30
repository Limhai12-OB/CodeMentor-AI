package com.codementor.explanation.internal;

import com.codementor.explanation.internal.ChatWeb.ChatMessageView;
import com.codementor.explanation.internal.ExplanationWeb.CitationRef;
import com.codementor.explanation.internal.ExplanationWeb.EvidenceRef;
import com.codementor.shared.CursorPage;
import com.codementor.shared.Ids;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** Append-only tutor conversation per project and learner (DATABASE_DESIGN.md §6.2). */
@Repository
class ChatRepository {

  static final int MAX_CONTENT = 30_000;
  private static final String COLUMNS =
      "id, role, content, citations::text AS c, evidence::text AS e, limited_evidence, model, outcome, created_at";

  private final JdbcClient jdbc;
  private final JsonMapper json;

  ChatRepository(JdbcClient jdbc, JsonMapper json) {
    this.jdbc = jdbc;
    this.json = json;
  }

  UUID append(
      UUID projectId,
      UUID userId,
      String role,
      String content,
      List<CitationRef> citations,
      List<EvidenceRef> evidence,
      boolean limited,
      @Nullable String model,
      @Nullable String outcome) {
    UUID id = Ids.newId();
    jdbc.sql(
            """
            INSERT INTO chat_message (id, project_id, user_id, role, content, citations, evidence, limited_evidence, model, outcome, created_at)
            VALUES (:id, :p, :u, :role, :content, :c::jsonb, :e::jsonb, :l, :m, :o, clock_timestamp())
            """)
        .param("id", id)
        .param("p", projectId)
        .param("u", userId)
        .param("role", role)
        .param(
            "content", content.length() > MAX_CONTENT ? content.substring(0, MAX_CONTENT) : content)
        .param("c", json.writeValueAsString(citations))
        .param("e", json.writeValueAsString(evidence))
        .param("l", limited)
        .param("m", model)
        .param("o", outcome)
        .update();
    return id;
  }

  /** The newest {@code n} messages, oldest first (the history window). */
  List<ChatMessageView> recent(UUID projectId, UUID userId, int n) {
    List<ChatMessageView> rows =
        new ArrayList<>(
            jdbc.sql(
                    "SELECT "
                        + COLUMNS
                        + " FROM chat_message WHERE project_id = :p AND user_id = :u ORDER BY created_at DESC, id DESC LIMIT :n")
                .param("p", projectId)
                .param("u", userId)
                .param("n", n)
                .query(this::row)
                .list());
    java.util.Collections.reverse(rows);
    return rows;
  }

  /** Newest first, cursor-paginated (API_CONTRACTS §2.6). */
  CursorPage<ChatMessageView> page(
      UUID projectId, UUID userId, int limit, CursorPage.@Nullable Position after) {
    List<ChatMessageView> rows =
        jdbc.sql(
                "SELECT "
                    + COLUMNS
                    + " FROM chat_message WHERE project_id = :p AND user_id = :u"
                    + (after == null ? "" : " AND (created_at, id) < (:t, :id)")
                    + " ORDER BY created_at DESC, id DESC LIMIT :n")
            .param("p", projectId)
            .param("u", userId)
            .param("t", after == null ? null : Timestamp.from(after.createdAt()))
            .param("id", after == null ? null : after.id())
            .param("n", limit + 1)
            .query(this::row)
            .list();
    String next = null;
    if (rows.size() > limit) {
      ChatMessageView last = rows.get(limit - 1);
      next = new CursorPage.Position(last.createdAt(), last.id()).encode();
      rows = rows.subList(0, limit);
    }
    return new CursorPage<>(rows, next);
  }

  int clear(UUID projectId, UUID userId) {
    return jdbc.sql("DELETE FROM chat_message WHERE project_id = :p AND user_id = :u")
        .param("p", projectId)
        .param("u", userId)
        .update();
  }

  private ChatMessageView row(ResultSet rs, int n) throws SQLException {
    return new ChatMessageView(
        rs.getObject("id", UUID.class),
        rs.getString("role"),
        rs.getString("content"),
        json.readValue(rs.getString("c"), new TypeReference<List<CitationRef>>() {}),
        json.readValue(rs.getString("e"), new TypeReference<List<EvidenceRef>>() {}),
        rs.getBoolean("limited_evidence"),
        rs.getString("model"),
        rs.getString("outcome"),
        rs.getTimestamp("created_at").toInstant());
  }
}
