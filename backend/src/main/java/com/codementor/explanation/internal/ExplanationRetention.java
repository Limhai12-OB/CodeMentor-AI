package com.codementor.explanation.internal;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Explanation cache retention (DATABASE_DESIGN §7): entries not served for 90 days are deleted; a
 * later request simply generates a fresh explanation.
 */
@Component
class ExplanationRetention {

  private static final Logger log = LoggerFactory.getLogger(ExplanationRetention.class);
  static final int KEEP_DAYS = 90;

  private final JdbcClient jdbc;

  ExplanationRetention(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @Scheduled(
      initialDelayString = "${codementor.maintenance.initial-delay:PT10M}",
      fixedDelayString = "${codementor.maintenance.interval:PT6H}")
  int prune() {
    int n =
        jdbc.sql("DELETE FROM explanation WHERE last_served_at < now() - make_interval(days => :d)")
            .param("d", KEEP_DAYS)
            .update();
    if (n > 0) log.info("Pruned {} cached explanation(s) not served for {} days", n, KEEP_DAYS);
    return n;
  }
}
