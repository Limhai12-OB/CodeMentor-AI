package com.codementor.ingestion.internal;

import com.codementor.shared.ApiException;
import com.codementor.shared.ApiPaths;
import com.codementor.shared.ErrorCode;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.io.IOException;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** Import API (API_CONTRACTS.md §3.2; FR-001–FR-009, FR-020). */
@RestController
@Validated
@Tag(name = "Imports")
@RequestMapping(ApiPaths.V1 + "/imports")
class ImportsController {

  private final ImportService imports;

  ImportsController(ImportService imports) {
    this.imports = imports;
  }

  @PostMapping(path = "/zip", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  @ResponseStatus(HttpStatus.ACCEPTED)
  @Operation(operationId = "importZip", summary = "Upload a project ZIP; extraction runs as a job")
  ImportWeb.ImportStarted zip(
      @RequestPart("file") MultipartFile file,
      @RequestPart(value = "name", required = false) @Nullable String name,
      @RequestParam(value = "focusPaths", required = false) @Nullable List<String> focusPaths) {
    if (file.isEmpty()) {
      throw new ApiException(
          ErrorCode.ZIP_INVALID, "The file is empty.", "Choose the ZIP of a project folder.");
    }
    try {
      return imports.startZip(file.getInputStream(), file.getOriginalFilename(), name, focusPaths);
    } catch (IOException e) {
      throw new ApiException(ErrorCode.ZIP_INVALID, "The upload couldn't be read.", "Try again.");
    }
  }

  @PostMapping("/github/resolve")
  @Operation(
      operationId = "resolveGithub",
      summary = "Check a public GitHub repository and resolve its commit")
  ImportWeb.Resolved resolve(@Valid @RequestBody ImportWeb.ResolveInput input) {
    return imports.resolveGithub(input.url());
  }

  @PostMapping("/github")
  @ResponseStatus(HttpStatus.ACCEPTED)
  @Operation(
      operationId = "importGithub",
      summary = "Import a public GitHub repository at a commit")
  ImportWeb.ImportStarted github(@Valid @RequestBody ImportWeb.GithubImportInput input) {
    return imports.startGithub(input);
  }

  @GetMapping("/duplicates")
  @Operation(
      operationId = "findDuplicates",
      summary = "Projects already imported from the same archive or commit")
  ImportWeb.Duplicates duplicates(
      @RequestParam(required = false) @Nullable String archiveSha256,
      @RequestParam(required = false) @Nullable String githubUrl,
      @RequestParam(required = false) @Nullable String commitSha) {
    return imports.duplicates(archiveSha256, githubUrl, commitSha);
  }
}
