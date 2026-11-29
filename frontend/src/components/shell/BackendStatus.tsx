"use client";

import { RotateCw, ServerCrash } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Tooltip, TooltipContent, TooltipTrigger } from "@/components/ui/tooltip";
import { ApiError, API_ORIGIN } from "@/lib/api/client";
import { useBackendStatus } from "@/features/system/useSystemInfo";
import { cn } from "@/lib/utils";

/** Compact backend connectivity indicator for the top bar (icon + text, never colour alone). */
export function BackendStatusIndicator() {
  const status = useBackendStatus();
  const state = status.isPending ? "checking" : status.isError ? "down" : "up";
  const label = { checking: "Connecting…", down: "Backend offline", up: "Backend connected" }[
    state
  ];
  return (
    <Tooltip>
      <TooltipTrigger asChild>
        <span
          role="status"
          className="inline-flex items-center gap-1.5 rounded-full px-2 py-1 text-xs text-foreground-secondary"
        >
          <span
            aria-hidden="true"
            className={cn(
              "size-2 rounded-full",
              state === "up" && "bg-success",
              state === "down" && "bg-danger",
              state === "checking" && "bg-foreground-muted",
            )}
          />
          <span className="hidden sm:inline">{label}</span>
          <span className="sr-only sm:hidden">{label}</span>
        </span>
      </TooltipTrigger>
      <TooltipContent>
        {state === "up" && status.data ? `CodeMentor backend ${status.data.version}` : API_ORIGIN}
      </TooltipContent>
    </Tooltip>
  );
}

/**
 * Global banner when the backend can't be reached (SCREEN_SPECIFICATION.md E23). Polling retries
 * automatically every few seconds; cached data stays visible meanwhile.
 */
export function BackendUnreachableBanner() {
  const status = useBackendStatus();
  const error = status.error;
  if (!(error instanceof ApiError) || !error.isNetworkError) return null;
  return (
    <div
      role="alert"
      className="flex flex-wrap items-center gap-3 border-b border-danger/40 bg-danger-subtle px-4 py-2 text-sm"
    >
      <ServerCrash className="size-4 shrink-0 text-danger" aria-hidden="true" />
      <p className="min-w-0 flex-1 text-foreground">
        <span className="font-semibold">Can&apos;t reach the CodeMentor backend</span>{" "}
        <span className="text-foreground-secondary">
          at {API_ORIGIN}. Start it with <code>./mvnw spring-boot:run</code> in{" "}
          <code>backend/</code>. Retrying automatically.
        </span>
      </p>
      <Button
        variant="secondary"
        size="sm"
        onClick={() => void status.refetch()}
        loading={status.isFetching}
      >
        {!status.isFetching ? <RotateCw aria-hidden="true" /> : null}
        Retry now
      </Button>
    </div>
  );
}
