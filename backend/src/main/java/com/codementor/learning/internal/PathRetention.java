package com.codementor.learning.internal;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Path cleanup (DATABASE_DESIGN §8.2): FAILED paths, and GENERATING paths whose job is no longer
 * running (interrupted by a restart), are deleted after 24 hours. Active and archived paths are
 * never touched.
 */
@Component
class PathRetention {

  private static final Logger log = LoggerFactory.getLogger(PathRetention.class);
  static final int KEEP_HOURS = 24;

  private final JdbcClient jdbc;

  PathRetention(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @Scheduled(
      initialDelayString = "${codementor.maintenance.initial-delay:PT10M}",
      fixedDelayString = "${codementor.maintenance.interval:PT6H}")
  int prune() {
    int n =
        jdbc.sql(
                """
                DELETE FROM learning_path p
                WHERE p.created_at < now() - make_interval(hours => :h)
                  AND (p.status = 'FAILED'
                       OR (p.status = 'GENERATING' AND NOT EXISTS (
                             SELECT 1 FROM job j WHERE j.id = p.generation_job_id
                               AND j.status IN ('QUEUED', 'RUNNING', 'CANCELLING'))))
                """)
            .param("h", KEEP_HOURS)
            .update();
    if (n > 0) log.info("Removed {} failed or abandoned learning path(s)", n);
    return n;
  }
}
