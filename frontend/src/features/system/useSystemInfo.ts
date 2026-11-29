"use client";

import { useQuery } from "@tanstack/react-query";
import { api, unwrap, type Schemas } from "@/lib/api/client";
import { queryKeys } from "@/lib/query/client";

export type SystemInfo = Schemas["SystemInfo"];

/** Backend facts for the dashboard and privacy pages (`GET /api/v1/system/info`). */
export function useSystemInfo() {
  return useQuery({
    queryKey: queryKeys.systemInfo,
    queryFn: ({ signal }) => unwrap(api.GET("/api/v1/system/info", { signal })),
  });
}

/**
 * Backend reachability for the global banner (E23). Polls every 15 s, and every 5 s while
 * unreachable, so the app recovers without a reload when the backend restarts (NFR-092).
 */
export function useBackendStatus() {
  return useQuery({
    queryKey: queryKeys.backendHealth,
    queryFn: ({ signal }) => unwrap(api.GET("/api/v1/system/info", { signal })),
    retry: false,
    refetchInterval: (query) => (query.state.status === "error" ? 5_000 : 15_000),
    refetchIntervalInBackground: false,
  });
}
