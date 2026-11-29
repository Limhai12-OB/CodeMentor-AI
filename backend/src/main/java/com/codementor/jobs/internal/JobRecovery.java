package com.codementor.jobs.internal;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Startup recovery (NFR-010): jobs that were queued or running when the process stopped are marked
 * {@code INTERRUPTED}. Resumable ones can be resumed via {@code POST /jobs/{id}/resume}.
 */
@Component
class JobRecovery {

  private static final Logger log = LoggerFactory.getLogger(JobRecovery.class);

  private final JobRepository repository;

  JobRecovery(JobRepository repository) {
    this.repository = repository;
  }

  @EventListener(ApplicationReadyEvent.class)
  void recover() {
    int interrupted = repository.markInterrupted();
    if (interrupted > 0) {
      log.warn("Marked {} unfinished job(s) as INTERRUPTED after restart", interrupted);
    }
  }
}
