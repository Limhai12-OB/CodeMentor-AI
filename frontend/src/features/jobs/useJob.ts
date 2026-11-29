"use client";

import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useEffect } from "react";
import { api, API_ORIGIN, CLIENT_HEADER, unwrap, type Schemas } from "@/lib/api/client";
import { readSse } from "@/lib/api/sse";
import { queryKeys } from "@/lib/query/client";

export type JobView = Schemas["JobView"];

const TERMINAL = new Set(["SUCCEEDED", "FAILED", "CANCELLED", "INTERRUPTED"]);

export function isTerminal(job: JobView | undefined): boolean {
  return !!job && TERMINAL.has(job.status);
}

/**
 * Follows a job (INTERACTION_SPECIFICATION §7): live updates over SSE (`/jobs/{id}/events`),
 * falling back to polling every 2 s if the stream can't be opened or drops.
 */
export function useJob(jobId: string | null) {
  const client = useQueryClient();
  const query = useQuery({
    queryKey: queryKeys.job(jobId ?? ""),
    queryFn: ({ signal }) =>
      unwrap(api.GET("/api/v1/jobs/{jobId}", { params: { path: { jobId: jobId ?? "" } }, signal })),
    enabled: jobId !== null,
    refetchInterval: (q) => (isTerminal(q.state.data) ? false : 2_000),
  });

  const terminal = isTerminal(query.data);
  useEffect(() => {
    if (!jobId || terminal) return;
    const controller = new AbortController();
    void (async () => {
      try {
        const response = await fetch(`${API_ORIGIN}/api/v1/jobs/${jobId}/events`, {
          headers: { Accept: "text/event-stream", [CLIENT_HEADER]: "web" },
          signal: controller.signal,
        });
        if (!response.ok || !response.body) return; // polling continues
        await readSse(response.body, (event) => {
          if (event.event === "warning" || !event.data) return;
          try {
            client.setQueryData(queryKeys.job(jobId), JSON.parse(event.data) as JobView);
          } catch {
            // ignore malformed event; polling keeps the view correct
          }
        });
      } catch {
        // network error or abort: polling continues
      }
    })();
    return () => controller.abort();
  }, [jobId, terminal, client]);

  return query;
}

export function useCancelJob() {
  const client = useQueryClient();
  return useMutation({
    mutationFn: (jobId: string) =>
      unwrap(api.POST("/api/v1/jobs/{jobId}/cancel", { params: { path: { jobId } } })),
    onSuccess: (job) => client.setQueryData(queryKeys.job(job.id), job),
  });
}
