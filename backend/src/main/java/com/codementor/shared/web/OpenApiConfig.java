package com.codementor.shared.web;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** OpenAPI document metadata (snapshot: backend/openapi.json, contract: API_CONTRACTS.md). */
@Configuration(proxyBeanMethods = false)
class OpenApiConfig {

  @Bean
  OpenAPI codeMentorOpenApi() {
    return new OpenAPI()
        .info(
            new Info()
                .title("CodeMentor AI API")
                .version("v1")
                .description(
                    "Local REST/SSE API of CodeMentor AI. Mutating requests require the header"
                        + " X-CodeMentor-Client: web. Errors are RFC 9457 Problem Details with a"
                        + " stable `code`."));
  }
}
