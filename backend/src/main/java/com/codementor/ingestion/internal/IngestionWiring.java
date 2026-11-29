package com.codementor.ingestion.internal;

import com.codementor.jobs.JobView;
import com.codementor.jobs.Jobs;
import com.codementor.project.ActiveJob;
import com.codementor.project.ActiveJobLookup;
import com.codementor.project.ProjectDeleting;
import com.codementor.shared.NetworkDestination;
import com.codementor.workspace.Workspace;
import jakarta.servlet.MultipartConfigElement;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Optional;
import java.util.UUID;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** Beans connecting ingestion to the rest of the application. */
@Configuration(proxyBeanMethods = false)
class IngestionWiring {

  /**
   * Multipart uploads are buffered on disk (never fully in memory) inside the private data
   * directory, with the configured size limit (REPOSITORY_PROCESSING.md §2.1).
   */
  @Bean
  MultipartConfigElement multipartConfig(Workspace workspace, IngestionProperties properties) {
    Path uploads = workspace.dataDir().resolve("uploads");
    try {
      Files.createDirectories(uploads);
      if (uploads.getFileSystem().supportedFileAttributeViews().contains("posix")) {
        Files.setPosixFilePermissions(uploads, PosixFilePermissions.fromString("rwx------"));
      }
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    long max = properties.maxUploadBytes();
    return new MultipartConfigElement(uploads.toString(), max, max + 1024 * 1024, 0);
  }

  @Bean
  NetworkDestination.Provider githubDestination(IngestionProperties properties) {
    return () ->
        new NetworkDestination(
            "api.github.com, codeload.github.com",
            "Public repository import (GitHub)",
            "Only when you import from a GitHub URL",
            false);
  }

  /** A project's running job, for project summaries. */
  @Component
  static class ImportJobs implements ActiveJobLookup {
    private final Jobs jobs;

    ImportJobs(Jobs jobs) {
      this.jobs = jobs;
    }

    @Override
    public Optional<ActiveJob> activeJob(UUID projectId) {
      return jobs.list(true, projectId).stream()
          .findFirst()
          .map((JobView j) -> new ActiveJob(j.id(), j.type().name(), j.status().name()));
    }

    /** Deleting a project cancels its running import first (API_CONTRACTS.md §3.2). */
    @EventListener
    void on(ProjectDeleting event) {
      for (JobView job : jobs.list(true, event.projectId())) {
        jobs.cancel(job.id());
      }
    }
  }
}
