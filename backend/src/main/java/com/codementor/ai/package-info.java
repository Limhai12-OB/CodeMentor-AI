/**
 * Local AI: Ollama client, model discovery, task routing, generation gate, load policy, prompt
 * templates, structured output, health checks and AI settings (docs/ai/MODEL_ROUTING.md,
 * AI_PIPELINE.md). Other modules use the {@link com.codementor.ai.AiGateway} API only.
 */
@ApplicationModule(displayName = "AI", allowedDependencies = "shared")
package com.codementor.ai;

import org.springframework.modulith.ApplicationModule;
