"use client";

import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { api, ApiError, unwrap, type Schemas } from "@/lib/api/client";
import { queryKeys } from "@/lib/query/client";

/** Learning paths (API_CONTRACTS.md §7). */

export type LearnerProfile = Schemas["LearnerProfile"];
export type LearnerProfileInput = Schemas["LearnerProfileInput"];
export type PathDetail = Schemas["LearningPathDetail"];
export type PathSummary = Schemas["LearningPathSummary"];
export type ModuleView = Schemas["ModuleView"];
export type TopicSummary = Schemas["TopicSummary"];
export type TopicView = Schemas["TopicView"];
export type TopicStatus = TopicSummary["status"];
export type Level = LearnerProfile["level"];

export function useLearnerProfile(projectId: string) {
  return useQuery({
    queryKey: queryKeys.projects.learnerProfile(projectId),
    queryFn: ({ signal }) =>
      unwrap(
        api.GET("/api/v1/projects/{projectId}/learner-profile", {
          params: { path: { projectId } },
          signal,
        }),
      ),
  });
}

/** The active path, or null when the project has none yet (404 PATH_NOT_FOUND). */
export function useActivePath(projectId: string) {
  return useQuery({
    queryKey: queryKeys.projects.activePath(projectId),
    queryFn: async ({ signal }) => {
      try {
        return await unwrap(
          api.GET("/api/v1/projects/{projectId}/learning-paths/active", {
            params: { path: { projectId } },
            signal,
          }),
        );
      } catch (e) {
        if (e instanceof ApiError && e.code === "PATH_NOT_FOUND") return null;
        throw e;
      }
    },
  });
}

export function usePath(pathId: string | null) {
  return useQuery({
    queryKey: queryKeys.learningPath(pathId ?? ""),
    queryFn: ({ signal }) =>
      unwrap(
        api.GET("/api/v1/learning-paths/{pathId}", {
          params: { path: { pathId: pathId ?? "" } },
          signal,
        }),
      ),
    enabled: pathId !== null,
  });
}

export function usePaths(projectId: string) {
  return useQuery({
    queryKey: queryKeys.projects.paths(projectId),
    queryFn: ({ signal }) =>
      unwrap(
        api.GET("/api/v1/projects/{projectId}/learning-paths", {
          params: { path: { projectId }, query: {} },
          signal,
        }),
      ),
  });
}

export function useTopic(topicId: string | null) {
  return useQuery({
    queryKey: queryKeys.topic(topicId ?? ""),
    queryFn: ({ signal }) =>
      unwrap(
        api.GET("/api/v1/topics/{topicId}", {
          params: { path: { topicId: topicId ?? "" } },
          signal,
        }),
      ),
    enabled: topicId !== null,
  });
}

/** Saves the profile, then starts generation (replacing the active path when confirmed). */
export function useGeneratePath(projectId: string) {
  const client = useQueryClient();
  return useMutation({
    mutationFn: async (input: { profile: LearnerProfileInput; replaceActive: boolean }) => {
      await unwrap(
        api.PUT("/api/v1/projects/{projectId}/learner-profile", {
          params: { path: { projectId } },
          body: input.profile,
        }),
      );
      return unwrap(
        api.POST("/api/v1/projects/{projectId}/learning-paths", {
          params: { path: { projectId } },
          body: { replaceActive: input.replaceActive },
        }),
      );
    },
    onSuccess: () =>
      client.invalidateQueries({ queryKey: queryKeys.projects.learnerProfile(projectId) }),
  });
}

export function useSetTopicStatus(projectId: string) {
  const client = useQueryClient();
  return useMutation({
    mutationFn: (input: { topicId: string; status: TopicStatus }) =>
      unwrap(
        api.PUT("/api/v1/topics/{topicId}/progress", {
          params: { path: { topicId: input.topicId } },
          body: { status: input.status },
        }),
      ),
    onSuccess: (_, input) => {
      void client.invalidateQueries({ queryKey: queryKeys.projects.activePath(projectId) });
      void client.invalidateQueries({ queryKey: queryKeys.topic(input.topicId) });
    },
  });
}

export type TopicMatch = Schemas["TopicMatch"];

/** Topics of the active path about a file, symbol or concepts (learning links, P6-16). */
export function useTopicLookup(
  projectId: string,
  q: { path?: string; symbolId?: string; concepts?: string[] } | null,
) {
  return useQuery({
    queryKey: ["projects", projectId, "topic-lookup", q],
    queryFn: ({ signal }) =>
      unwrap(
        api.GET("/api/v1/projects/{projectId}/learning-paths/active/topics/lookup", {
          params: {
            path: { projectId },
            query: {
              path: q?.path,
              symbolId: q?.symbolId,
              concept: q?.concepts?.length ? q.concepts : undefined,
            },
          },
          signal,
        }),
      ),
    enabled: q !== null,
    staleTime: 60_000,
  });
}
