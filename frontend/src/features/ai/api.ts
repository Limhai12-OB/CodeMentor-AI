"use client";

import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { api, ApiError, unwrap, type Schemas } from "@/lib/api/client";
import { queryKeys } from "@/lib/query/client";

/** AI settings and status data (API_CONTRACTS.md §10). */

export type AiStatus = Schemas["AiStatus"];
export type ModelInfo = Schemas["ModelInfo"];
export type LoadedModel = Schemas["LoadedModel"];
export type ConnectionSettings = Schemas["ConnectionSettings"];
export type ConnectionTestResult = Schemas["ConnectionTestResult"];
export type ModelRoute = Schemas["ModelRoute"];
export type ModelRouteInput = Schemas["ModelRouteInput"];
export type RoutingSettings = Schemas["RoutingSettings"];
export type RuntimeSettings = Schemas["RuntimeSettings"];
export type RuntimeInput = Schemas["RuntimeInput"];
export type SettingsWarning = Schemas["SettingsWarning"];
export type HealthReport = Schemas["HealthReport"];
export type TaskType = NonNullable<ModelRoute["taskType"]>;

/** `If-Match` header for optimistic settings versions. */
const ifMatch = (version: number) => ({ "If-Match": `"${version}"` });

/**
 * Global AI status for the top-bar pill and degraded mode (FR-136). The backend caches probes for
 * 10 s; polling every 15 s (5 s while unavailable) lets the UI recover when Ollama starts.
 */
export function useAiStatus() {
  return useQuery({
    queryKey: queryKeys.ai.status,
    queryFn: ({ signal }) => unwrap(api.GET("/api/v1/ai/status", { signal })),
    refetchInterval: (query) => (query.state.data?.state === "UNAVAILABLE" ? 5_000 : 15_000),
    refetchIntervalInBackground: false,
  });
}

export function useModels() {
  return useQuery({
    queryKey: queryKeys.ai.models,
    queryFn: ({ signal }) => unwrap(api.GET("/api/v1/ai/models", { signal })),
    retry: false,
  });
}

export function useLoadedModels() {
  return useQuery({
    queryKey: queryKeys.ai.loaded,
    queryFn: ({ signal }) => unwrap(api.GET("/api/v1/ai/models/loaded", { signal })),
    refetchInterval: 15_000,
    retry: false,
  });
}

export function useConnection() {
  return useQuery({
    queryKey: queryKeys.ai.connection,
    queryFn: ({ signal }) => unwrap(api.GET("/api/v1/ai/connection", { signal })),
  });
}

export function useRouting() {
  return useQuery({
    queryKey: queryKeys.ai.routing,
    queryFn: ({ signal }) => unwrap(api.GET("/api/v1/ai/routing", { signal })),
  });
}

export function useRuntime() {
  return useQuery({
    queryKey: queryKeys.ai.runtime,
    queryFn: ({ signal }) => unwrap(api.GET("/api/v1/ai/runtime", { signal })),
  });
}

/** Re-reads everything AI-related after a change (status, models, routing all depend on it). */
function useInvalidateAi() {
  const client = useQueryClient();
  return () => client.invalidateQueries({ queryKey: queryKeys.ai.all });
}

export function useRefreshModels() {
  const client = useQueryClient();
  const invalidate = useInvalidateAi();
  return useMutation({
    mutationFn: () => unwrap(api.POST("/api/v1/ai/models/refresh")),
    onSuccess: (models) => {
      client.setQueryData(queryKeys.ai.models, models);
      void invalidate();
    },
  });
}

export function useUnloadModel() {
  const invalidate = useInvalidateAi();
  return useMutation({
    mutationFn: (model: string) =>
      unwrap(api.POST("/api/v1/ai/models/{model}/unload", { params: { path: { model } } })),
    onSettled: () => void invalidate(),
  });
}

export function useTestConnection() {
  return useMutation({
    mutationFn: (baseUrl: string) =>
      unwrap(api.POST("/api/v1/ai/connection/test", { body: { baseUrl } })),
  });
}

export function useUpdateConnection() {
  const invalidate = useInvalidateAi();
  const client = useQueryClient();
  return useMutation({
    mutationFn: (input: { baseUrl: string; confirmNonLoopback?: boolean; version: number }) =>
      unwrap(
        api.PUT("/api/v1/ai/connection", {
          body: { baseUrl: input.baseUrl, confirmNonLoopback: input.confirmNonLoopback },
          headers: ifMatch(input.version),
        }),
      ),
    onSuccess: () => {
      void invalidate();
      void client.invalidateQueries({ queryKey: queryKeys.systemInfo });
    },
  });
}

export function useUpdateRoute() {
  const invalidate = useInvalidateAi();
  return useMutation({
    mutationFn: (input: { route: ModelRouteInput; version: number }) =>
      unwrap(
        api.PUT("/api/v1/ai/routing/{taskType}", {
          params: { path: { taskType: input.route.taskType as NonNullable<TaskType> } },
          body: input.route,
          headers: ifMatch(input.version),
        }),
      ),
    onSettled: () => void invalidate(),
  });
}

export function useUpdateRuntime() {
  const client = useQueryClient();
  return useMutation({
    mutationFn: (input: { runtime: RuntimeInput; version: number }) =>
      unwrap(
        api.PUT("/api/v1/ai/runtime", { body: input.runtime, headers: ifMatch(input.version) }),
      ),
    onSuccess: (result) => client.setQueryData(queryKeys.ai.runtime, result.settings),
  });
}

export function useHealthCheck() {
  const invalidate = useInvalidateAi();
  return useMutation({
    mutationFn: () => unwrap(api.POST("/api/v1/ai/health-check", { body: {} })),
    onSettled: () => void invalidate(),
  });
}

export function useResetAiSettings() {
  const invalidate = useInvalidateAi();
  return useMutation({
    mutationFn: () => unwrap(api.POST("/api/v1/ai/settings/reset", { body: { confirm: true } })),
    onSettled: () => void invalidate(),
  });
}

/** True for the error the backend returns when another tab changed the same settings. */
export function isVersionConflict(error: unknown): boolean {
  return error instanceof ApiError && error.code === "SETTINGS_VERSION_CONFLICT";
}
