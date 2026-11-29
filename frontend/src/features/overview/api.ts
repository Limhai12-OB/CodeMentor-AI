"use client";

import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { api, unwrap, type Schemas } from "@/lib/api/client";
import { queryKeys } from "@/lib/query/client";

/** Overview facts (API_CONTRACTS.md §4). */

export type OverviewView = Schemas["OverviewView"];
export type ModuleGraphView = Schemas["ModuleGraphView"];
export type ModuleNodeView = Schemas["ModuleNodeView"];
export type TechnologyView = Schemas["TechnologyView"];

const BUSY = new Set(["IMPORTING", "ANALYZING", "INDEXING"]);

/** Everything the Overview shows; polls while a job runs so panels fill in as stages finish. */
export function useOverview(projectId: string) {
  return useQuery({
    queryKey: queryKeys.projects.overview(projectId),
    queryFn: ({ signal }) =>
      unwrap(
        api.GET("/api/v1/projects/{projectId}/overview", {
          params: { path: { projectId } },
          signal,
        }),
      ),
    refetchInterval: (q) => {
      const s = q.state.data?.status;
      return s && (s.activeJob || BUSY.has(s.projectStatus)) ? 3_000 : false;
    },
  });
}

export function useModuleFiles(projectId: string, moduleId: string | null) {
  return useQuery({
    queryKey: queryKeys.projects.moduleFiles(projectId, moduleId ?? ""),
    queryFn: ({ signal }) =>
      unwrap(
        api.GET("/api/v1/projects/{projectId}/modules/{moduleId}/files", {
          params: { path: { projectId, moduleId: moduleId ?? "" } },
          signal,
        }),
      ),
    enabled: moduleId !== null,
    staleTime: Infinity,
  });
}

/** Re-analyze (facts + index) or rebuild only the search index. */
export function useTriggerAnalysis(projectId: string) {
  const client = useQueryClient();
  return useMutation({
    mutationFn: (scope: "ANALYSIS_AND_INDEX" | "INDEX_ONLY") =>
      unwrap(
        api.POST("/api/v1/projects/{projectId}/analysis", {
          params: { path: { projectId } },
          body: { mode: scope === "INDEX_ONLY" ? "INCREMENTAL" : "FULL", scope },
        }),
      ),
    onSettled: () => {
      void client.invalidateQueries({ queryKey: queryKeys.projects.overview(projectId) });
      void client.invalidateQueries({ queryKey: queryKeys.projects.detail(projectId) });
    },
  });
}
