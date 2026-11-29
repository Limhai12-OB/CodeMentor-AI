import { QueryClient } from "@tanstack/react-query";
import { ApiError } from "@/lib/api/client";

/**
 * Query defaults (FRONTEND_ARCHITECTURE.md §8): retry network errors and 5xx twice with backoff,
 * never retry 4xx, never retry mutations automatically.
 */
export function createQueryClient(): QueryClient {
  return new QueryClient({
    defaultOptions: {
      queries: {
        staleTime: 10_000,
        refetchOnWindowFocus: false,
        retry: (failureCount, error) => {
          if (error instanceof ApiError && !error.retryable) return false;
          return failureCount < 2;
        },
        retryDelay: (attempt) => Math.min(1000 * 2 ** attempt, 8000),
      },
      mutations: { retry: false },
    },
  });
}

/** Query-key factory: keeps cache keys consistent across features. */
export const queryKeys = {
  systemInfo: ["system", "info"] as const,
  backendHealth: ["system", "health"] as const,
  projects: {
    all: ["projects"] as const,
    list: (params: Record<string, unknown>) => ["projects", "list", params] as const,
    detail: (id: string) => ["projects", id] as const,
    tree: (id: string, path: string) => ["projects", id, "tree", path] as const,
    content: (id: string, path: string) => ["projects", id, "content", path] as const,
    analysisStatus: (id: string) => ["projects", id, "analysis-status"] as const,
    overview: (id: string) => ["projects", id, "overview"] as const,
    learnerProfile: (id: string) => ["projects", id, "learner-profile"] as const,
    paths: (id: string) => ["projects", id, "learning-paths"] as const,
    activePath: (id: string) => ["projects", id, "learning-paths", "active"] as const,
    moduleFiles: (id: string, moduleId: string) => ["projects", id, "modules", moduleId] as const,
    search: (id: string, request: Record<string, unknown>) =>
      ["projects", id, "search", request] as const,
  },
  job: (id: string) => ["jobs", id] as const,
  learningPath: (id: string) => ["learning-paths", id] as const,
  topic: (id: string) => ["topics", id] as const,
  ai: {
    all: ["ai"] as const,
    status: ["ai", "status"] as const,
    models: ["ai", "models"] as const,
    loaded: ["ai", "models", "loaded"] as const,
    connection: ["ai", "connection"] as const,
    routing: ["ai", "routing"] as const,
    runtime: ["ai", "runtime"] as const,
  },
};
