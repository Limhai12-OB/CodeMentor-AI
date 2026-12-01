package com.codementor.ai.internal;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Generation-log retention: metadata rows older than 90 days are deleted (DATABASE_DESIGN §9). */
@Component
class GenerationLogRetention {

  private static final Logger log = LoggerFactory.getLogger(GenerationLogRetention.class);
  static final int KEEP_DAYS = 90;

  private final JdbcClient jdbc;

  GenerationLogRetention(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @Scheduled(
      initialDelayString = "${codementor.maintenance.initial-delay:PT10M}",
      fixedDelayString = "${codementor.maintenance.interval:PT6H}")
  int prune() {
    int n =
        jdbc.sql(
                "DELETE FROM ai_generation_log WHERE created_at < now() - make_interval(days => :d)")
            .param("d", KEEP_DAYS)
            .update();
    if (n > 0) log.info("Pruned {} generation log row(s) older than {} days", n, KEEP_DAYS);
    return n;
  }
}
