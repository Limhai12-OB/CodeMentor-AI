package com.codementor.ingestion.internal;

import com.codementor.ingestion.internal.GithubUrlValidator.GithubRepo;
import com.codementor.jobs.JobRef;
import com.codementor.jobs.JobType;
import com.codementor.jobs.Jobs;
import com.codementor.project.NewProject;
import com.codementor.project.Projects;
import com.codementor.project.SourceType;
import com.codementor.shared.ApiException;
import com.codementor.shared.ErrorCode;
import com.codementor.shared.Ids;
import com.codementor.workspace.PathRules;
import com.codementor.workspace.UnsafePathException;
import com.codementor.workspace.Workspace;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;

/** Starts imports: validates input, stores the archive, creates the project and the job. */
@Service
class ImportService {

  private final Projects projects;
  private final Workspace workspace;
  private final Jobs jobs;
  private final GithubClient github;
  private final IngestionProperties properties;

  ImportService(
      Projects projects,
      Workspace workspace,
      Jobs jobs,
      GithubClient github,
      IngestionProperties properties) {
    this.projects = projects;
    this.workspace = workspace;
    this.jobs = jobs;
    this.github = github;
    this.properties = properties;
  }

  ImportWeb.ImportStarted startZip(
      InputStream upload,
      @Nullable String originalFilename,
      @Nullable String name,
      @Nullable List<String> focusPaths) {
    List<String> focus = focusPaths(focusPaths);
    String filename = sanitizeFilename(originalFilename);
    UUID id = Ids.newId();
    workspace.create(id);
    ArchiveStore.Stored stored;
    try (upload) {
      stored =
          ArchiveStore.store(
              upload,
              workspace.tmpDir(id).resolve(ImportPipeline.UPLOAD),
              properties.maxUploadBytes());
    } catch (IOException | RuntimeException e) {
      workspace.delete(id);
      if (e instanceof RuntimeException re) {
        throw re;
      }
      throw new ApiException(ErrorCode.ZIP_INVALID, "The upload couldn't be read.", "Try again.");
    }
    String projectName = projectName(name, filename == null ? "project" : stripZip(filename));
    try {
      projects.create(
          new NewProject(
              id, projectName, SourceType.ZIP, null, null, null, stored.sha256(), filename, focus));
    } catch (RuntimeException e) {
      workspace.delete(id);
      throw e;
    }
    Map<String, Object> params = new HashMap<>();
    params.put("source", "ZIP");
    params.put("focusPaths", focus);
    return started(id, params);
  }

  ImportWeb.Resolved resolveGithub(String url) {
    GithubRepo repo = GithubUrlValidator.validate(url);
    GithubClient.Resolved r = github.resolve(repo);
    return new ImportWeb.Resolved(
        r.owner(),
        r.repo(),
        r.ref(),
        r.defaultBranch(),
        r.commitSha(),
        r.sizeKb(),
        projects.duplicatesByGithub(canonical(r.owner(), r.repo()), r.commitSha()));
  }

  ImportWeb.ImportStarted startGithub(ImportWeb.GithubImportInput input) {
    GithubRepo repo = GithubUrlValidator.validate(input.url());
    List<String> focus = focusPaths(input.focusPaths());
    String owner = repo.owner();
    String name = repo.repo();
    String ref = repo.ref();
    String sha = input.commitSha();
    if (sha == null || !sha.matches("[0-9a-f]{40}")) {
      if (sha != null) {
        throw new ApiException(
            ErrorCode.VALIDATION_FAILED, "commitSha must be a 40-character lowercase hex SHA.");
      }
      GithubClient.Resolved r = github.resolve(repo);
      owner = r.owner();
      name = r.repo();
      ref = r.ref();
      sha = r.commitSha();
    }
    UUID id = Ids.newId();
    workspace.create(id);
    try {
      projects.create(
          new NewProject(
              id,
              projectName(input.name(), name),
              SourceType.GITHUB,
              canonical(owner, name),
              ref,
              sha,
              null,
              null,
              focus));
    } catch (RuntimeException e) {
      workspace.delete(id);
      throw e;
    }
    Map<String, Object> params = new HashMap<>();
    params.put("source", "GITHUB");
    params.put("owner", owner);
    params.put("repo", name);
    params.put("commitSha", sha);
    params.put("focusPaths", focus);
    return started(id, params);
  }

  ImportWeb.Duplicates duplicates(
      @Nullable String archiveSha256, @Nullable String githubUrl, @Nullable String commitSha) {
    if (archiveSha256 != null) {
      if (!archiveSha256.matches("[0-9a-f]{64}")) {
        throw new ApiException(
            ErrorCode.VALIDATION_FAILED, "archiveSha256 must be 64 lowercase hex characters.");
      }
      return new ImportWeb.Duplicates(projects.duplicatesByArchive(archiveSha256));
    }
    if (githubUrl != null && commitSha != null) {
      GithubRepo repo = GithubUrlValidator.validate(githubUrl);
      if (!commitSha.matches("[0-9a-f]{40}")) {
        throw new ApiException(
            ErrorCode.VALIDATION_FAILED, "commitSha must be 40 lowercase hex characters.");
      }
      return new ImportWeb.Duplicates(projects.duplicatesByGithub(repo.canonicalUrl(), commitSha));
    }
    throw new ApiException(
        ErrorCode.VALIDATION_FAILED, "Give archiveSha256, or githubUrl and commitSha.");
  }

  private ImportWeb.ImportStarted started(UUID projectId, Map<String, Object> params) {
    JobRef job;
    try {
      job = jobs.submit(JobType.IMPORT_PIPELINE, projectId, params);
    } catch (RuntimeException e) {
      projects.delete(projectId);
      throw e;
    }
    return new ImportWeb.ImportStarted(projects.summary(projectId).orElseThrow(), job);
  }

  private static String canonical(String owner, String repo) {
    return "https://github.com/" + owner + "/" + repo;
  }

  private static List<String> focusPaths(@Nullable List<String> raw) {
    List<String> out = new ArrayList<>();
    if (raw == null) {
      return out;
    }
    for (String p : raw) {
      if (p == null || p.isBlank()) {
        continue;
      }
      try {
        String n = PathRules.normalize(p);
        if (!out.contains(n)) {
          out.add(n);
        }
      } catch (UnsafePathException e) {
        throw new ApiException(ErrorCode.PATH_INVALID, "Invalid focus folder: " + e.getMessage());
      }
    }
    return out;
  }

  /** Only the last path segment, printable, ≤ 255 chars (it's displayed, never used as a path). */
  static @Nullable String sanitizeFilename(@Nullable String original) {
    if (original == null || original.isBlank()) {
      return null;
    }
    String name = original.replace('\\', '/');
    name = name.substring(name.lastIndexOf('/') + 1).replaceAll("[\\p{Cntrl}]", "").strip();
    if (name.isEmpty()) {
      return null;
    }
    return name.length() > 255 ? name.substring(0, 255) : name;
  }

  private static String stripZip(String filename) {
    return filename.toLowerCase().endsWith(".zip")
        ? filename.substring(0, filename.length() - 4)
        : filename;
  }

  private static String projectName(@Nullable String requested, String fallback) {
    String name = requested == null || requested.isBlank() ? fallback : requested.strip();
    name = name.replaceAll("[\\p{Cntrl}]", "");
    if (name.isBlank()) {
      name = "project";
    }
    return name.length() > 120 ? name.substring(0, 120) : name;
  }
}
