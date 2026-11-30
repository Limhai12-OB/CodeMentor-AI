package com.codementor.explanation.internal;

import com.codementor.explanation.internal.ChatWeb.ChatMessageView;
import com.codementor.explanation.internal.ChatWeb.ChatRequest;
import com.codementor.shared.ApiPaths;
import com.codementor.shared.CursorPage;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/** Project tutor chat (API_CONTRACTS.md §6.4). */
@RestController
@Validated
@Tag(name = "Tutor")
@RequestMapping(ApiPaths.V1)
class ChatController {

  private final ChatService service;

  ChatController(ChatService service) {
    this.service = service;
  }

  @GetMapping("/projects/{projectId}/chat/messages")
  @Operation(
      operationId = "listChatMessages",
      summary = "The tutor conversation (newest first, cursor-paginated)")
  CursorPage<ChatMessageView> messages(
      @PathVariable UUID projectId,
      @RequestParam(defaultValue = "50") @Min(1) @Max(200) int limit,
      @RequestParam(required = false) String cursor) {
    return service.messages(projectId, limit, cursor);
  }

  @PostMapping(
      path = "/projects/{projectId}/chat/messages",
      produces = MediaType.TEXT_EVENT_STREAM_VALUE)
  @Operation(
      operationId = "sendChatMessage",
      summary = "Ask the tutor (SSE: queue, meta, thinking, delta, done, error)")
  SseEmitter send(@PathVariable UUID projectId, @Valid @RequestBody ChatRequest request) {
    return service.send(projectId, request);
  }

  @DeleteMapping("/projects/{projectId}/chat/messages")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  @Operation(operationId = "clearChat", summary = "Clear the conversation (confirm=true required)")
  void clear(@PathVariable UUID projectId, @RequestParam(defaultValue = "false") boolean confirm) {
    service.clear(projectId, confirm);
  }
}
