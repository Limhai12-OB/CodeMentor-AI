"use client";

import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { api, ApiError, unwrap, type Schemas } from "@/lib/api/client";
import { queryKeys } from "@/lib/query/client";

export type LessonView = Schemas["LessonView"];
export type LessonListItem = Schemas["LessonListItem"];

const lessonKey = (topicId: string) => ["topics", topicId, "lesson"] as const;
const lessonsKey = (projectId: string) => ["projects", projectId, "lessons"] as const;

/** The current lesson of a topic, or null when none has been generated (404 LESSON_NOT_GENERATED). */
export function useLesson(topicId: string) {
  return useQuery({
    queryKey: lessonKey(topicId),
    queryFn: async ({ signal }) => {
      try {
        return await unwrap(
          api.GET("/api/v1/topics/{topicId}/lesson", { params: { path: { topicId } }, signal }),
        );
      } catch (e) {
        if (e instanceof ApiError && e.code === "LESSON_NOT_GENERATED") return null;
        throw e;
      }
    },
  });
}

export function useLessons(projectId: string) {
  return useQuery({
    queryKey: lessonsKey(projectId),
    queryFn: ({ signal }) =>
      unwrap(
        api.GET("/api/v1/projects/{projectId}/lessons", {
          params: { path: { projectId } },
          signal,
        }),
      ),
  });
}

/** Refreshes everything a lesson change affects (lesson, topic, map, lesson list). */
export function useRefreshLesson(projectId: string, topicId: string) {
  const client = useQueryClient();
  return () => {
    void client.invalidateQueries({ queryKey: lessonKey(topicId) });
    void client.invalidateQueries({ queryKey: queryKeys.topic(topicId) });
    void client.invalidateQueries({ queryKey: queryKeys.projects.activePath(projectId) });
    void client.invalidateQueries({ queryKey: lessonsKey(projectId) });
  };
}

/** Opening a lesson moves a not-started topic to IN_PROGRESS (P7-08). */
export function useLessonViewed(projectId: string, topicId: string) {
  const refresh = useRefreshLesson(projectId, topicId);
  return useMutation({
    mutationFn: () =>
      api.POST("/api/v1/topics/{topicId}/lesson/viewed", { params: { path: { topicId } } }),
    onSuccess: refresh,
  });
}

export function useCompleteLesson(projectId: string, topicId: string) {
  const refresh = useRefreshLesson(projectId, topicId);
  return useMutation({
    mutationFn: () =>
      unwrap(
        api.POST("/api/v1/topics/{topicId}/lesson/complete", { params: { path: { topicId } } }),
      ),
    onSuccess: refresh,
  });
}
