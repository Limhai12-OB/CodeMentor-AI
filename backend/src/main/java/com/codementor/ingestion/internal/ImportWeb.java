package com.codementor.ingestion.internal;

import com.codementor.jobs.JobRef;
import com.codementor.project.ProjectSummary;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.jspecify.annotations.Nullable;

/** Bodies of the import API (API_CONTRACTS.md §3.2). */
final class ImportWeb {

  private ImportWeb() {}

  @Schema(name = "ImportStarted")
  record ImportStarted(ProjectSummary project, JobRef job) {}

  @Schema(name = "GithubResolveInput")
  record ResolveInput(@NotBlank @Size(max = 500) String url) {}

  @Schema(name = "GithubResolved")
  record Resolved(
      String owner,
      String repo,
      String ref,
      String defaultBranch,
      String commitSha,
      @Nullable Long sizeKb,
      List<ProjectSummary> duplicates) {}

  @Schema(name = "GithubImportInput")
  record GithubImportInput(
      @NotBlank @Size(max = 500) String url,
      @Nullable @Size(min = 40, max = 40) String commitSha,
      @Nullable @Size(min = 1, max = 120) String name,
      @Nullable @Size(max = 50) List<String> focusPaths) {}

  @Schema(name = "Duplicates")
  record Duplicates(List<ProjectSummary> duplicates) {}
}
