"use client";

import { useInfiniteQuery, useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { api, unwrap, type Schemas } from "@/lib/api/client";

export type DashboardView = Schemas["DashboardView"];
export type ContinueLearning = Schemas["ContinueLearning"];
export type Recommendation = Schemas["Recommendation"];
export type HistoryEntry = Schemas["HistoryEntry"];
export type ProgressSummary = Schemas["ProgressSummary"];
export type MasteryView = Schemas["MasteryView"];
export type ConceptMastery = Schemas["ConceptMastery"];
export type SessionView = Schemas["SessionView"];

export const progressKeys = {
  dashboard: ["dashboard"] as const,
  summary: (projectId: string) => ["projects", projectId, "progress"] as const,
  mastery: (projectId: string) => ["projects", projectId, "progress", "mastery"] as const,
  history: (projectId: string, type: string) =>
    ["projects", projectId, "progress", "history", type] as const,
  sessions: (projectId: string) => ["projects", projectId, "progress", "sessions"] as const,
  recommendations: (projectId: string) => ["projects", projectId, "recommendations"] as const,
};

export function useDashboard() {
  return useQuery({
    queryKey: progressKeys.dashboard,
    queryFn: ({ signal }) => unwrap(api.GET("/api/v1/dashboard", { signal })),
  });
}

/** Lesson page of a topic. */
export const topicHref = (projectId: string, topicId: string) =>
  `/projects/${projectId}/learn/topics/${topicId}`;

/** Short local date and time for history rows. */
export function formatWhen(iso: string, now: Date = new Date()): string {
  const d = new Date(iso);
  const sameDay = d.toDateString() === now.toDateString();
  return sameDay
    ? d.toLocaleTimeString(undefined, { hour: "2-digit", minute: "2-digit" })
    : d.toLocaleDateString(undefined, { month: "short", day: "numeric" });
}

export function useProgressSummary(projectId: string) {
  return useQuery({
    queryKey: progressKeys.summary(projectId),
    queryFn: ({ signal }) =>
      unwrap(
        api.GET("/api/v1/projects/{projectId}/progress", {
          params: { path: { projectId } },
          signal,
        }),
      ),
  });
}

export function useMastery(projectId: string) {
  return useQuery({
    queryKey: progressKeys.mastery(projectId),
    queryFn: ({ signal }) =>
      unwrap(
        api.GET("/api/v1/projects/{projectId}/progress/mastery", {
          params: { path: { projectId } },
          signal,
        }),
      ),
  });
}

export function useRecommendations(projectId: string) {
  return useQuery({
    queryKey: progressKeys.recommendations(projectId),
    queryFn: ({ signal }) =>
      unwrap(
        api.GET("/api/v1/projects/{projectId}/recommendations", {
          params: { path: { projectId } },
          signal,
        }),
      ),
  });
}

/** Learning history, newest first; "" means every type. */
export function useHistory(projectId: string, type: string) {
  return useInfiniteQuery({
    queryKey: progressKeys.history(projectId, type),
    initialPageParam: undefined as string | undefined,
    queryFn: ({ pageParam, signal }) =>
      unwrap(
        api.GET("/api/v1/projects/{projectId}/progress/history", {
          params: {
            path: { projectId },
            query: { limit: 20, cursor: pageParam, type: type === "" ? undefined : type },
          },
          signal,
        }),
      ),
    getNextPageParam: (last) => last.nextCursor ?? undefined,
  });
}

/** FR-118: clears progress, attempts, mastery and history of this project. */
export function useResetProgress(projectId: string) {
  const client = useQueryClient();
  return useMutation({
    mutationFn: (confirmName: string) =>
      unwrap(
        api.POST("/api/v1/projects/{projectId}/progress/reset", {
          params: { path: { projectId } },
          body: { confirmName },
        }),
      ),
    onSuccess: () => {
      void client.invalidateQueries({ queryKey: ["projects", projectId] });
      void client.invalidateQueries({ queryKey: ["topics"] });
      void client.invalidateQueries({ queryKey: ["learning-paths"] });
      void client.invalidateQueries({ queryKey: ["attempts"] });
      void client.invalidateQueries({ queryKey: progressKeys.dashboard });
    },
  });
}

export const HISTORY_TYPES: { value: string; label: string }[] = [
  { value: "", label: "All activity" },
  { value: "LESSON_OPENED", label: "Lessons opened" },
  { value: "LESSON_COMPLETED", label: "Lessons finished" },
  { value: "QUIZ_ATTEMPTED", label: "Quizzes" },
  { value: "EXPLANATION_REQUESTED", label: "Explanations and tutor" },
  { value: "TOPIC_STATUS_CHANGED", label: "Topic status" },
  { value: "HINT_USED", label: "Hints" },
  { value: "ANSWER_DISPUTED", label: "Disputes" },
  { value: "PATH_GENERATED", label: "Learning paths" },
];

export const BAND_LABEL: Record<string, string> = {
  STRONG: "Strong",
  DEVELOPING: "Developing",
  NEEDS_REVIEW: "Needs review",
  NOT_ENOUGH_DATA: "Not enough data",
};
