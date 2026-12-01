package com.codementor.jobs.internal;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Job retention (DATABASE_DESIGN.md §3.2, §10): finished jobs older than 30 days are deleted,
 * keeping each project's latest 10 (and the latest 10 without a project). Events go with their job
 * (cascade); rows that point at a job keep working (SET NULL).
 */
@Component
class JobRetention {

  private static final Logger log = LoggerFactory.getLogger(JobRetention.class);
  static final int KEEP_DAYS = 30;
  static final int KEEP_PER_PROJECT = 10;

  private final JdbcClient jdbc;

  JobRetention(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @Scheduled(
      initialDelayString = "${codementor.maintenance.initial-delay:PT10M}",
      fixedDelayString = "${codementor.maintenance.interval:PT6H}")
  int prune() {
    int n =
        jdbc.sql(
                """
                DELETE FROM job j USING (
                  SELECT id, row_number() OVER (PARTITION BY project_id ORDER BY created_at DESC, id DESC) AS rn
                  FROM job WHERE status IN ('SUCCEEDED', 'FAILED', 'CANCELLED')
                ) ranked
                WHERE j.id = ranked.id AND ranked.rn > :keep
                  AND coalesce(j.finished_at, j.updated_at) < now() - make_interval(days => :days)
                """)
            .param("keep", KEEP_PER_PROJECT)
            .param("days", KEEP_DAYS)
            .update();
    if (n > 0) log.info("Pruned {} finished job(s) older than {} days", n, KEEP_DAYS);
    return n;
  }
}
