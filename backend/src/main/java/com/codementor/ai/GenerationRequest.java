package com.codementor.ai;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * A generation request. Either a prompt template (id + variables, rendered by the template
 * registry) or explicit messages must be given.
 *
 * @param task routed task type (decides model and options)
 * @param projectId project for metadata logs (nullable)
 * @param templateId prompt template id, e.g. {@code explanation.symbol} (nullable when messages)
 * @param variables template variables
 * @param messages explicit chat messages (nullable when a template is used)
 * @param interactive interactive requests are served before background ones
 * @param seed overrides the route's seed (a grading second opinion); null keeps the route's
 */
public record GenerationRequest(
    TaskType task,
    UUID projectId,
    String templateId,
    Map<String, Object> variables,
    List<ChatMessage> messages,
    boolean interactive,
    @Nullable Integer seed) {

  public GenerationRequest {
    Objects.requireNonNull(task, "task");
    if (task.isEmbedding()) {
      throw new IllegalArgumentException("Use AiGateway.embed for embeddings");
    }
    if ((templateId == null) == (messages == null || messages.isEmpty())) {
      throw new IllegalArgumentException("Provide either a template or messages");
    }
    variables = variables == null ? Map.of() : Map.copyOf(variables);
    messages = messages == null ? List.of() : List.copyOf(messages);
  }

  public static GenerationRequest ofTemplate(
      TaskType task,
      UUID projectId,
      String templateId,
      Map<String, Object> variables,
      boolean interactive) {
    return new GenerationRequest(task, projectId, templateId, variables, null, interactive, null);
  }

  public static GenerationRequest ofMessages(
      TaskType task, List<ChatMessage> messages, boolean interactive) {
    return new GenerationRequest(task, null, null, null, messages, interactive, null);
  }

  /** The same request with another sampling seed. */
  public GenerationRequest withSeed(int newSeed) {
    return new GenerationRequest(
        task,
        projectId,
        templateId,
        variables,
        messages.isEmpty() ? null : messages,
        interactive,
        newSeed);
  }

  /** A chat message; role is {@code system}, {@code user} or {@code assistant}. */
  public record ChatMessage(String role, String content) {
    public ChatMessage {
      if (!role.equals("system") && !role.equals("user") && !role.equals("assistant")) {
        throw new IllegalArgumentException("Unsupported role " + role);
      }
      Objects.requireNonNull(content, "content");
    }
  }
}
