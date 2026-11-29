package com.codementor.project.internal;

import com.codementor.workspace.InventoryLookup;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** PathGuard's database allow-list: the project_file inventory. */
@Component
class ProjectInventoryLookup implements InventoryLookup {

  private final ProjectRepository repository;

  ProjectInventoryLookup(ProjectRepository repository) {
    this.repository = repository;
  }

  @Override
  public boolean isInventoried(UUID projectId, String normalizedPath) {
    return repository.fileExists(projectId, normalizedPath);
  }
}
