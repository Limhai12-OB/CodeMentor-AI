package com.codementor;

import static org.assertj.core.api.Assertions.assertThat;

import com.codementor.shared.Ids;
import com.codementor.shared.LocalUser;
import com.codementor.support.AbstractIntegrationTest;
import java.lang.reflect.Method;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * P10-11: retention jobs delete exactly what DATABASE_DESIGN §10 says and nothing else. Each module
 * owns its job (package-private); the test calls them through the application context.
 */
class RetentionIT extends AbstractIntegrationTest {

  @Autowired JdbcClient jdbc;
  @Autowired ApplicationContext context;

  UUID project;

  @BeforeEach
  void project() {
    project = Ids.newId();
    jdbc.sql(
            "INSERT INTO project (id, name, status, source_type, archive_sha256) VALUES (:id, 'retention-it', 'READY', 'ZIP', repeat('b', 64))")
        .param("id", project)
        .update();
  }

  @AfterEach
  void cleanup() {
    jdbc.sql("DELETE FROM job WHERE project_id = :p").param("p", project).update();
    jdbc.sql("DELETE FROM project WHERE id = :p").param("p", project).update();
  }

  int prune(String className) throws Exception {
    Class<?> type = Class.forName(className);
    Object bean = context.getBean(type);
    Method m = type.getDeclaredMethod("prune");
    m.setAccessible(true);
    return (int) m.invoke(bean);
  }

  @Test
  void finishedJobsOlderThan30DaysGoButEachProjectKeepsItsLatest10() throws Exception {
    for (int i = 0; i < 12; i++) job("SUCCEEDED", 40 + i); // 12 old finished jobs
    UUID running = job("RUNNING", 60);
    UUID recent = job("FAILED", 2);
    prune("com.codementor.jobs.internal.JobRetention");
    List<UUID> left =
        jdbc.sql("SELECT id FROM job WHERE project_id = :p")
            .param("p", project)
            .query(UUID.class)
            .list();
    // The recent failure and 9 old jobs fill the latest 10 of the finished ones; 3 old ones go.
    assertThat(left).contains(running, recent).hasSize(11);
  }

  @Test
  void generationLogRowsOlderThan90DaysGo() throws Exception {
    UUID old = logRow(100);
    UUID fresh = logRow(10);
    prune("com.codementor.ai.internal.GenerationLogRetention");
    assertThat(exists("ai_generation_log", old)).isFalse();
    assertThat(exists("ai_generation_log", fresh)).isTrue();
  }

  @Test
  void explanationsNotServedFor90DaysGo() throws Exception {
    UUID stale = explanation("a", 91);
    UUID served = explanation("b", 5);
    prune("com.codementor.explanation.internal.ExplanationRetention");
    assertThat(exists("explanation", stale)).isFalse();
    assertThat(exists("explanation", served)).isTrue();
  }

  @Test
  void failedAndAbandonedPathsGoAfter24HoursButActiveAndRunningOnesStay() throws Exception {
    UUID failedOld = path("FAILED", 30, null);
    UUID failedNew = path("FAILED", 1, null);
    UUID abandoned = path("GENERATING", 30, job("INTERRUPTED", 2));
    UUID stillRunning = path("GENERATING", 30, job("RUNNING", 0));
    UUID active = path("ACTIVE", 100, null);
    prune("com.codementor.learning.internal.PathRetention");
    assertThat(exists("learning_path", failedOld)).isFalse();
    assertThat(exists("learning_path", abandoned)).isFalse();
    assertThat(exists("learning_path", failedNew)).isTrue();
    assertThat(exists("learning_path", stillRunning)).isTrue();
    assertThat(exists("learning_path", active)).isTrue();
  }

  // ------------------------------------------------------------------------------ seeds

  UUID job(String status, int daysAgo) {
    UUID id = Ids.newId();
    jdbc.sql(
            """
            INSERT INTO job (id, type, project_id, status, created_at, updated_at, finished_at)
            VALUES (:id, 'REINDEX', :p, :s, now() - make_interval(days => :d), now() - make_interval(days => :d),
                    CASE WHEN :s IN ('SUCCEEDED', 'FAILED', 'CANCELLED') THEN now() - make_interval(days => :d) END)
            """)
        .param("id", id)
        .param("p", project)
        .param("s", status)
        .param("d", daysAgo)
        .update();
    return id;
  }

  UUID logRow(int daysAgo) {
    UUID id = Ids.newId();
    jdbc.sql(
            "INSERT INTO ai_generation_log (id, created_at, project_id, task_type, model, outcome) VALUES (:id, now() - make_interval(days => :d), :p, 'QUICK_TASK', 'm', 'OK')")
        .param("id", id)
        .param("d", daysAgo)
        .param("p", project)
        .update();
    return id;
  }

  UUID explanation(String key, int daysSinceServed) {
    UUID id = Ids.newId();
    jdbc.sql(
            """
            INSERT INTO explanation (id, project_id, kind, target_type, target_key, depth, content_sha256, model,
                                     prompt_template, prompt_version, body_md, last_served_at)
            VALUES (:id, :p, 'EXPLANATION', 'CONCEPT', :k, 'BEGINNER', repeat('c', 64), 'm', 't', 1, 'x',
                    now() - make_interval(days => :d))
            """)
        .param("id", id)
        .param("p", project)
        .param("k", key)
        .param("d", daysSinceServed)
        .update();
    return id;
  }

  UUID path(String status, int hoursAgo, UUID jobId) {
    UUID id = Ids.newId();
    jdbc.sql(
            """
            INSERT INTO learning_path (id, project_id, user_id, status, profile_snapshot, generation_job_id, created_at,
                                       activated_at)
            VALUES (:id, :p, :u, :s, '{}', :j, now() - make_interval(hours => :h),
                    CASE WHEN :s = 'ACTIVE' THEN now() END)
            """)
        .param("id", id)
        .param("p", project)
        .param("u", LocalUser.ID)
        .param("s", status)
        .param("j", jobId)
        .param("h", hoursAgo)
        .update();
    return id;
  }

  boolean exists(String table, UUID id) {
    return jdbc.sql("SELECT count(*) FROM " + table + " WHERE id = :id")
            .param("id", id)
            .query(Long.class)
            .single()
        > 0;
  }
}
