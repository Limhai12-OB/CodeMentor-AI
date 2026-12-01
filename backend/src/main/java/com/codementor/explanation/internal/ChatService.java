package com.codementor.explanation.internal;

import com.codementor.ai.AiGateway;
import com.codementor.ai.GenerationRequest;
import com.codementor.ai.StructuredOutput;
import com.codementor.ai.TaskType;
import com.codementor.explanation.internal.ChatWeb.ChatContextInput;
import com.codementor.explanation.internal.ChatWeb.ChatMessageView;
import com.codementor.explanation.internal.ChatWeb.ChatRequest;
import com.codementor.explanation.internal.ContextRecipes.Context;
import com.codementor.explanation.internal.ContextRecipes.Target;
import com.codementor.explanation.internal.ContextRecipes.Turn;
import com.codementor.explanation.internal.ExplanationWeb.EvidenceRef;
import com.codementor.grounding.CitationValidator;
import com.codementor.grounding.GenerationStreams;
import com.codementor.grounding.PromptText;
import com.codementor.shared.ApiException;
import com.codementor.shared.CursorPage;
import com.codementor.shared.ErrorCode;
import com.codementor.shared.LearningActivity;
import com.codementor.shared.LocalUser;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import tools.jackson.databind.json.JsonMapper;

/**
 * Project tutor chat (RAG_SPECIFICATION.md §4, PROMPT_DESIGN §5.2–5.3; FR-079–FR-081): the last
 * messages form the history window; a follow-up is rewritten into a standalone search query
 * (QUICK_TASK, JSON) and falls back to the raw message if that fails; the answer streams with
 * validated citations and the limited-evidence flag.
 */
@Service
class ChatService {

  private static final Logger log = LoggerFactory.getLogger(ChatService.class);
  static final int HISTORY = 6;
  static final int EVIDENCE_BUDGET = 3_500;

  /** Output of chat.rewrite_query. */
  record Rewrite(String query, List<String> symbols) {}

  private final ContextRecipes recipes;
  private final ChatRepository repository;
  private final GenerationStreams streams;
  private final ExplanationService explanations;
  private final AiGateway ai;
  private final JsonMapper json;
  private final ApplicationEventPublisher events;

  ChatService(
      ContextRecipes recipes,
      ChatRepository repository,
      GenerationStreams streams,
      ExplanationService explanations,
      AiGateway ai,
      JsonMapper json,
      ApplicationEventPublisher events) {
    this.events = events;
    this.recipes = recipes;
    this.repository = repository;
    this.streams = streams;
    this.explanations = explanations;
    this.ai = ai;
    this.json = json;
  }

  SseEmitter send(UUID projectId, ChatRequest request) {
    explanations.requireReady(projectId);
    Target pointedAt = target(request.context());
    List<ChatMessageView> history = repository.recent(projectId, LocalUser.ID, HISTORY);
    String question = request.content().strip();
    String query = history.isEmpty() ? question : rewrite(projectId, history, question);
    List<Turn> turns = history.stream().map(m -> new Turn(m.role(), m.content())).toList();
    // Built before the user message is stored, so a refused request (e.g. sensitive file) leaves no
    // trace.
    Context c = recipes.chat(projectId, question, query, pointedAt, turns, EVIDENCE_BUDGET);
    UUID userMessage =
        repository.append(
            projectId, LocalUser.ID, "USER", question, List.of(), List.of(), false, null, null);
    // History (FR-111): a tutor question is an explanation request; the text itself isn't copied.
    events.publishEvent(
        new LearningActivity(
            LearningActivity.Type.EXPLANATION_REQUESTED,
            projectId,
            LocalUser.ID,
            null,
            "CHAT",
            userMessage,
            Map.of("targetType", pointedAt == null ? "CHAT" : "CHAT_" + pointedAt.type())));

    CitationValidator validator =
        new CitationValidator(c.evidence(), explanations.files(projectId));
    Map<String, Object> vars = new LinkedHashMap<>(c.templateVars());
    vars.put("level_label", "intermediate");
    vars.put("language", "English");
    List<EvidenceRef> evidence = ExplanationService.evidenceRefs(c.evidence());
    return streams.generate(
        GenerationRequest.ofTemplate(TaskType.TUTOR_CHAT, projectId, c.template(), vars, true),
        validator,
        new GenerationStreams.Handler() {
          @Override
          public Map<String, Object> meta(
              @Nullable String generationId, String model, boolean fallbackUsed) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("generationId", generationId);
            m.put("model", model);
            m.put("fallbackUsed", fallbackUsed);
            m.put("taskType", TaskType.TUTOR_CHAT.name());
            m.put("evidence", evidence);
            m.put("relatedCode", List.of());
            m.put("limitedEvidence", c.limited());
            m.put("cached", false);
            m.put("userMessageId", userMessage);
            m.put("searchQuery", query);
            return m;
          }

          @Override
          public Map<String, Object> done(GenerationStreams.Finished f) {
            String markdown = f.validated().text();
            String outcome = f.result().stopped() ? "STOPPED" : "OK";
            var citations = ExplanationService.citations(f.validated());
            UUID id =
                repository.append(
                    projectId,
                    LocalUser.ID,
                    "ASSISTANT",
                    markdown,
                    citations,
                    evidence,
                    c.limited(),
                    f.result().model(),
                    outcome);
            Map<String, Object> d = new LinkedHashMap<>();
            d.put("id", id);
            d.put("markdown", markdown);
            d.put("citations", citations);
            d.put("stats", ExplanationService.stats(f.result(), f.validated().rejections().size()));
            d.put("outcome", outcome);
            return d;
          }
        });
  }

  CursorPage<ChatMessageView> messages(UUID projectId, int limit, @Nullable String cursor) {
    explanations.requireExists(projectId);
    return repository.page(
        projectId, LocalUser.ID, limit, cursor == null ? null : CursorPage.Position.decode(cursor));
  }

  void clear(UUID projectId, boolean confirm) {
    explanations.requireExists(projectId);
    if (!confirm) {
      throw new ApiException(
          ErrorCode.CONFIRMATION_REQUIRED,
          "Confirm to clear the conversation.",
          "Repeat with confirm=true.");
    }
    repository.clear(projectId, LocalUser.ID);
  }

  /** Standalone query for a follow-up; the raw message if the rewrite fails for any reason. */
  String rewrite(UUID projectId, List<ChatMessageView> history, String message) {
    try {
      List<String> previous =
          history.stream()
              .filter(m -> m.role().equals("USER"))
              .map(m -> m.content().length() > 300 ? m.content().substring(0, 300) : m.content())
              .toList();
      Map<String, Object> vars = new LinkedHashMap<>();
      vars.put("recent_symbols", json.writeValueAsString(List.of()));
      vars.put(
          "prev_turns",
          PromptText.escape(
              String.join(
                  " | ", previous.subList(Math.max(0, previous.size() - 2), previous.size()))));
      vars.put("message", PromptText.escape(message));
      vars.put(
          "schema_summary", "{\"query\": string (max 20 words), \"symbols\": string[] (max 5)}");
      Rewrite r =
          ai.generateStructured(
                  GenerationRequest.ofTemplate(
                      TaskType.QUICK_TASK, projectId, "chat.rewrite_query", vars, true),
                  new StructuredOutput<>("chat-rewrite", Rewrite.class))
              .value();
      String query = (r.query() + " " + String.join(" ", r.symbols())).strip();
      return query.isEmpty() ? message : query;
    } catch (ApiException e) {
      log.info("Query rewrite failed ({}); searching with the message itself", e.code());
      return message;
    }
  }

  private static @Nullable Target target(@Nullable ChatContextInput c) {
    if (c == null) return null;
    if (c.symbolId() != null) return new Target("SYMBOL", null, c.symbolId(), null, null, null);
    if (c.path() == null || c.path().isBlank()) return null;
    if (c.startLine() != null && c.endLine() != null)
      return new Target("RANGE", c.path(), null, c.startLine(), c.endLine(), null);
    return new Target("FILE", c.path(), null, null, null, null);
  }
}
