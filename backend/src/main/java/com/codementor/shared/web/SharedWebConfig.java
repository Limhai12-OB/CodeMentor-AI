package com.codementor.shared.web;

import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Infrastructure beans shared by all modules. */
@Configuration(proxyBeanMethods = false)
class SharedWebConfig {

  /** UTC clock; tests may replace it to control time. */
  @Bean
  Clock clock() {
    return Clock.systemUTC();
  }
}
