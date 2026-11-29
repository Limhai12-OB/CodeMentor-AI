package com.codementor.ai.internal;

import com.codementor.shared.ApiException;
import com.codementor.shared.ErrorCode;

/** Maps Ollama call failures to user-facing error codes (MODEL_ROUTING.md §7.7). */
final class AiErrors {

  private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(AiErrors.class);

  private AiErrors() {}

  static ApiException map(OllamaCallException e) {
    return switch (e.kind()) {
      case UNREACHABLE ->
          new ApiException(
              ErrorCode.AI_UNAVAILABLE,
              "Ollama isn't reachable.",
              "Start Ollama (the app, or `ollama serve`) and check the address in AI settings.");
      case TIMEOUT ->
          new ApiException(
              ErrorCode.GENERATION_TIMEOUT,
              "The model took too long to respond.",
              "Try again, or choose a smaller model or LOW_MEMORY mode in AI settings.");
      case CANCELLED ->
          new ApiException(ErrorCode.GENERATION_INTERRUPTED, "The request was cancelled.");
      case STREAM_ERROR ->
          new ApiException(ErrorCode.AI_ERROR, "Ollama reported an error: " + e.getMessage());
      case PROTOCOL -> new ApiException(ErrorCode.AI_ERROR, "Unexpected response from Ollama.");
      case HTTP_ERROR -> mapHttp(e);
    };
  }

  private static ApiException mapHttp(OllamaCallException e) {
    String message = e.getMessage() == null ? "" : e.getMessage();
    return switch (e.status()) {
      case 404 ->
          new ApiException(
              ErrorCode.MODEL_NOT_INSTALLED,
              "Ollama doesn't have this model: " + message,
              "Install it with `ollama pull <model>` or choose another model in AI settings.");
      case 503 ->
          new ApiException(
              ErrorCode.AI_BUSY,
              "Ollama is busy (request queue full).",
              "Wait a moment and retry.");
      case 400 -> {
        // A 400 means CodeMentor sent a bad request (a bug), so it's logged loudly. API_CONTRACTS
        // has
        // no separate code for it; users see AI_ERROR (MODEL_ROUTING.md §7.7 reconciled).
        log.error("Ollama rejected a request as invalid (400): {}", message);
        yield new ApiException(ErrorCode.AI_ERROR, "Ollama rejected the request: " + message);
      }
      default ->
          message.toLowerCase().contains("memory")
              ? new ApiException(
                  ErrorCode.MODEL_LOAD_FAILED,
                  "Ollama couldn't load the model: " + message,
                  "Free memory, choose a smaller model, or use LOW_MEMORY mode.")
              : new ApiException(ErrorCode.AI_ERROR, "Ollama returned an error: " + message);
    };
  }
}
