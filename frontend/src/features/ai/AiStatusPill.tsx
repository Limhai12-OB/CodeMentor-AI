"use client";

import { Check, Cpu, TriangleAlert, X } from "lucide-react";
import Link from "next/link";
import { CopyCommand } from "@/components/common/CopyCommand";
import { StatusBadge } from "@/components/common/StatusBadge";
import { Button } from "@/components/ui/button";
import { Popover, PopoverContent, PopoverTrigger } from "@/components/ui/popover";
import { cn } from "@/lib/utils";
import { useHealthCheck, useRouting, type AiStatus } from "./api";
import { useAiAvailability, type AiAvailabilityState } from "./useAiAvailability";

const LABELS: Record<AiAvailabilityState, string> = {
  checking: "Checking AI…",
  ready: "AI ready",
  degraded: "AI degraded",
  unavailable: "AI unavailable",
};

const DOT: Record<AiAvailabilityState, string> = {
  checking: "bg-foreground-muted",
  ready: "bg-success",
  degraded: "bg-warning",
  unavailable: "bg-danger",
};

/**
 * Global AI status (SCREEN_SPECIFICATION.md S0, FR-136): a pill in the top bar with a popover
 * showing the Ollama version, assigned models, loaded models and quick actions.
 */
export function AiStatusPill() {
  const { state, status } = useAiAvailability();
  const label = LABELS[state];
  return (
    <Popover>
      <PopoverTrigger asChild>
        <button
          type="button"
          aria-label={`${label}. Show AI status`}
          className="inline-flex items-center gap-1.5 rounded-full px-2 py-1 text-xs text-foreground-secondary outline-none hover:bg-surface-2 focus-visible:ring-3 focus-visible:ring-ring/50"
        >
          <span aria-hidden="true" className={cn("size-2 rounded-full", DOT[state])} />
          <span className="hidden sm:inline">{label}</span>
        </button>
      </PopoverTrigger>
      <PopoverContent aria-label="AI status">
        <AiStatusDetails state={state} status={status} />
      </PopoverContent>
    </Popover>
  );
}

/** AI status summary shared by the top-bar popover and the dashboard (S0, S1). */
export function AiStatusDetails({
  state,
  status,
}: {
  state: AiAvailabilityState;
  status: AiStatus | undefined;
}) {
  const routing = useRouting();
  const health = useHealthCheck();

  if (state === "checking" || !status) {
    return <p role="status">Checking the local AI…</p>;
  }

  if (!status.ollamaReachable) {
    return (
      <div className="space-y-3">
        <StatusBadge kind="danger" label="Ollama isn't running" />
        <p className="text-foreground-secondary">
          AI explanations and lessons need Ollama. Everything else still works. Start it with:
        </p>
        <CopyCommand command="ollama serve" />
        <p className="text-xs text-foreground-muted">Looking for Ollama at {status.baseUrl}</p>
        <Button asChild variant="secondary" size="sm" className="w-full">
          <Link href="/settings/ai">Open AI settings</Link>
        </Button>
      </div>
    );
  }

  const missing = new Map(status.missingModels.map((m) => [m.task, m]));
  return (
    <div className="space-y-3">
      <div className="flex items-center justify-between gap-2">
        <StatusBadge
          kind={state === "ready" ? "success" : "warning"}
          label={state === "ready" ? "Ready" : "Some models missing"}
        />
        <span className="text-xs text-foreground-muted">Ollama {status.ollamaVersion}</span>
      </div>

      {routing.data ? (
        <ul aria-label="Assigned models" className="space-y-1">
          {routing.data.routes.map((r) => {
            const m = missing.get(r.taskType);
            return (
              <li key={r.taskType} className="flex items-center gap-2">
                {m ? (
                  m.fallbackAvailable ? (
                    <TriangleAlert className="size-3.5 text-warning" aria-label="Using fallback" />
                  ) : (
                    <X className="size-3.5 text-danger" aria-label="Missing" />
                  )
                ) : (
                  <Check className="size-3.5 text-success" aria-label="Installed" />
                )}
                <span className="flex-1 text-foreground-secondary">{r.label}</span>
                <span className="font-mono text-xs">
                  {m?.fallbackAvailable ? `${m.fallbackModel} (fallback)` : r.model}
                </span>
              </li>
            );
          })}
        </ul>
      ) : null}

      <p className="flex items-center gap-1.5 text-xs text-foreground-secondary">
        <Cpu className="size-3.5" aria-hidden="true" />
        {status.loadedModels.length === 0
          ? "No models loaded in memory"
          : `Loaded: ${status.loadedModels.join(", ")}`}
      </p>

      {health.data ? (
        <p role="status" className="text-xs">
          Health check: <span className="font-semibold">{health.data.overall}</span>
        </p>
      ) : null}
      {health.isError ? (
        <p role="alert" className="text-xs text-danger">
          Health check failed: {health.error.message}
        </p>
      ) : null}

      <div className="flex gap-2">
        <Button
          variant="secondary"
          size="sm"
          className="flex-1"
          loading={health.isPending}
          onClick={() => health.mutate()}
        >
          Run health check
        </Button>
        <Button asChild variant="ghost" size="sm" className="flex-1">
          <Link href="/settings/ai">Open AI settings</Link>
        </Button>
      </div>
    </div>
  );
}
