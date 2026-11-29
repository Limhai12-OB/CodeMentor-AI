"use client";

import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { api, unwrap, type Schemas } from "@/lib/api/client";
import { queryKeys } from "@/lib/query/client";

/** Projects and files (API_CONTRACTS.md §3, §5). */

export type ProjectSummary = Schemas["ProjectSummary"];
export type ProjectDetail = Schemas["ProjectDetail"];
export type TreeNode = Schemas["TreeNode"];
export type FileContent = Schemas["FileContent"];
export type ProjectSort = "lastOpenedAt,desc" | "name,asc" | "createdAt,desc";

export function useProjects(sort: ProjectSort = "lastOpenedAt,desc", size = 100) {
  return useQuery({
    queryKey: queryKeys.projects.list({ sort, size }),
    queryFn: ({ signal }) =>
      unwrap(api.GET("/api/v1/projects", { params: { query: { sort, size, page: 0 } }, signal })),
    // Keep statuses of importing projects fresh.
    refetchInterval: (q) =>
      q.state.data?.items.some((p) => p.status === "IMPORTING" || p.activeJob) ? 3_000 : false,
  });
}

export function useProject(projectId: string) {
  return useQuery({
    queryKey: queryKeys.projects.detail(projectId),
    queryFn: ({ signal }) =>
      unwrap(api.GET("/api/v1/projects/{projectId}", { params: { path: { projectId } }, signal })),
  });
}

export function useRenameProject() {
  const client = useQueryClient();
  return useMutation({
    mutationFn: (input: { projectId: string; name: string }) =>
      unwrap(
        api.PATCH("/api/v1/projects/{projectId}", {
          params: { path: { projectId: input.projectId } },
          body: { name: input.name },
        }),
      ),
    onSuccess: () => client.invalidateQueries({ queryKey: queryKeys.projects.all }),
  });
}

export function useDeleteProject() {
  const client = useQueryClient();
  return useMutation({
    mutationFn: (input: { projectId: string; confirmName: string }) =>
      unwrap(
        api.DELETE("/api/v1/projects/{projectId}", {
          params: {
            path: { projectId: input.projectId },
            query: { confirmName: input.confirmName },
          },
        }),
      ),
    onSuccess: () => client.invalidateQueries({ queryKey: queryKeys.projects.all }),
  });
}

export function useMarkOpened() {
  return useMutation({
    mutationFn: (projectId: string) =>
      unwrap(api.POST("/api/v1/projects/{projectId}/opened", { params: { path: { projectId } } })),
  });
}

export function useFileTree(projectId: string, path: string, enabled = true) {
  return useQuery({
    queryKey: queryKeys.projects.tree(projectId, path),
    queryFn: ({ signal }) =>
      unwrap(
        api.GET("/api/v1/projects/{projectId}/files/tree", {
          params: { path: { projectId }, query: { path, depth: 1, offset: 0 } },
          signal,
        }),
      ),
    enabled,
    staleTime: Infinity, // source files are immutable after import
  });
}

export function useFileContent(projectId: string, path: string | null) {
  return useQuery({
    queryKey: queryKeys.projects.content(projectId, path ?? ""),
    queryFn: ({ signal }) =>
      unwrap(
        api.GET("/api/v1/projects/{projectId}/files/content", {
          params: { path: { projectId }, query: { path: path ?? "" } },
          signal,
        }),
      ),
    enabled: path !== null,
    staleTime: Infinity,
  });
}
