package com.codementor.ai.internal;

import org.springframework.beans.factory.InitializingBean;
import org.springframework.stereotype.Component;

/**
 * Inserts default AI settings rows if absent (idempotent; never overwrites user choices) and points
 * the Ollama client at the configured URL.
 */
@Component
class AiSettingsInitializer implements InitializingBean {

  private final AiSettingsStore store;
  private final AiProperties properties;
  private final OllamaClient client;

  AiSettingsInitializer(AiSettingsStore store, AiProperties properties, OllamaClient client) {
    this.store = store;
    this.properties = properties;
    this.client = client;
  }

  @Override
  public void afterPropertiesSet() {
    store.insertRuntimeIfAbsent(properties.defaultOllamaUrl());
    AiSettings.defaultRoutes().values().forEach(store::insertRouteIfAbsent);
    client.setBaseUrlSupplier(() -> store.runtime().ollamaBaseUrl());
  }
}
