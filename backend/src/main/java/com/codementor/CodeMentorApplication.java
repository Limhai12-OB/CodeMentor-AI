package com.codementor;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.modulith.Modulithic;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * CodeMentor AI backend: a modular monolith. Each top-level package below {@code com.codementor} is
 * a Spring Modulith application module (see docs/architecture/BACKEND_ARCHITECTURE.md §2).
 */
@SpringBootApplication
@ConfigurationPropertiesScan
@EnableScheduling
@Modulithic(sharedModules = "shared")
public class CodeMentorApplication {

  public static void main(String[] args) {
    SpringApplication.run(CodeMentorApplication.class, args);
  }
}
