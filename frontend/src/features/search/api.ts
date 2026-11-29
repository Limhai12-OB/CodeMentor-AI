"use client";

import {
  keepPreviousData,
  useInfiniteQuery,
  useMutation,
  useQuery,
  useQueryClient,
} from "@tanstack/react-query";
import { api, unwrap, type Schemas } from "@/lib/api/client";
import { queryKeys } from "@/lib/query/client";

/** Search and analysis status (API_CONTRACTS.md §4, §6.2). */

export type SearchMode = "HYBRID" | "KEYWORD" | "SEMANTIC";
export type SearchFilters = Schemas["SearchFilters"];
export type SearchResult = Schemas["SearchResult"];
export type SearchResponse = Schemas["SearchResponse"];
export type AnalysisStatus = Schemas["AnalysisStatus"];

export const PAGE_SIZE = 20;

export interface SearchInput {
  query: string;
  mode: SearchMode;
  filters: SearchFilters;
}

/** Runs only for a submitted, non-empty query; "Load more" fetches the next page. */
export function useSearch(projectId: string, input: SearchInput | null) {
  return useInfiniteQuery({
    queryKey: queryKeys.projects.search(projectId, { ...input }),
    queryFn: ({ pageParam, signal }) =>
      unwrap(
        api.POST("/api/v1/projects/{projectId}/search", {
          params: { path: { projectId } },
          body: {
            query: input?.query ?? "",
            mode: input?.mode ?? null,
            filters: input?.filters ?? null,
            page: pageParam,
            size: PAGE_SIZE,
          },
          signal,
        }),
      ),
    initialPageParam: 0,
    getNextPageParam: (last) => (last.page + 1 < last.totalPages ? last.page + 1 : undefined),
    enabled: input !== null && input.query.trim().length > 0,
    placeholderData: keepPreviousData, // previous results stay visible (dimmed) while loading
    staleTime: 30_000,
  });
}

/** Analysis/index status; polls while something is being built. */
export function useAnalysisStatus(projectId: string) {
  return useQuery({
    queryKey: queryKeys.projects.analysisStatus(projectId),
    queryFn: ({ signal }) =>
      unwrap(
        api.GET("/api/v1/projects/{projectId}/analysis/status", {
          params: { path: { projectId } },
          signal,
        }),
      ),
    refetchInterval: (q) => {
      const s = q.state.data;
      return s && (s.activeJob || s.index.state === "BUILDING") ? 3_000 : false;
    },
  });
}

/** "Resume indexing" (E16): rebuilds the search index and computes embeddings. */
export function useRebuildIndex(projectId: string) {
  const client = useQueryClient();
  return useMutation({
    mutationFn: () =>
      unwrap(
        api.POST("/api/v1/projects/{projectId}/analysis", {
          params: { path: { projectId } },
          body: { mode: "INCREMENTAL", scope: "INDEX_ONLY" },
        }),
      ),
    onSettled: () =>
      client.invalidateQueries({ queryKey: queryKeys.projects.analysisStatus(projectId) }),
  });
}
