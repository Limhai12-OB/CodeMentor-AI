"use client";

import { useQuery } from "@tanstack/react-query";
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
