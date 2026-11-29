package com.codementor.ai.internal;

import com.codementor.shared.NetworkDestination;
import java.net.URI;
import org.springframework.stereotype.Component;

/** Reports the configured Ollama address for the Privacy page (FR-140). */
@Component
class OllamaNetworkDestination implements NetworkDestination.Provider {

  private final AiSettingsStore settings;

  OllamaNetworkDestination(AiSettingsStore settings) {
    this.settings = settings;
  }

  @Override
  public NetworkDestination networkDestination() {
    String url = settings.runtime().ollamaBaseUrl();
    URI uri = URI.create(url);
    String host = uri.getHost() + (uri.getPort() > 0 ? ":" + uri.getPort() : "");
    return new NetworkDestination(
        host,
        "Local AI inference (Ollama)",
        "AI features, model discovery and health checks",
        UrlRules.isLocal(url));
  }
}
