"use client";

import { Check, Circle, LoaderCircle, X } from "lucide-react";
import { Button } from "@/components/ui/button";
import { cn } from "@/lib/utils";

export type JobProgressStatus =
  "QUEUED" | "RUNNING" | "CANCELLING" | "SUCCEEDED" | "FAILED" | "CANCELLED" | "INTERRUPTED";

interface JobProgressProps {
  title: string;
  /** Ordered stage names, e.g. ["Extract", "Scan", "Analyze", "Index"]. */
  stages: string[];
  currentStage?: string | null;
  status: JobProgressStatus;
  /** 0..1, or null/undefined when not measurable (indeterminate bar). */
  progress?: number | null;
  message?: string | null;
  elapsedMs?: number;
  etaMs?: number | null;
  onCancel?: () => void;
  cancelLabel?: string;
  className?: string;
}

export function formatDuration(ms: number): string {
  const total = Math.max(0, Math.round(ms / 1000));
  const m = Math.floor(total / 60);
  const s = total % 60;
  return m >= 60
    ? `${Math.floor(m / 60)}:${String(m % 60).padStart(2, "0")}:${String(s).padStart(2, "0")}`
    : `${m}:${String(s).padStart(2, "0")}`;
}

/**
 * Long-running job feedback (FR-151, INTERACTION_SPECIFICATION.md §7): stage stepper, determinate
 * or indeterminate bar, elapsed time / ETA and a cancel action. Status changes are announced
 * politely to screen readers.
 */
export function JobProgress({
  title,
  stages,
  currentStage,
  status,
  progress,
  message,
  elapsedMs,
  etaMs,
  onCancel,
  cancelLabel = "Cancel",
  className,
}: JobProgressProps) {
  const currentIndex = currentStage ? stages.indexOf(currentStage) : -1;
  const active = status === "QUEUED" || status === "RUNNING" || status === "CANCELLING";
  const percent = progress == null ? null : Math.round(progress * 100);

  return (
    <section
      aria-label={title}
      className={cn(
        "space-y-3 rounded-xl border border-border bg-surface-1 p-4 shadow-card",
        className,
      )}
    >
      <div className="flex items-center justify-between gap-3">
        <h3 className="font-semibold text-foreground">{title}</h3>
        {onCancel && active ? (
          <Button
            variant="secondary"
            size="sm"
            onClick={onCancel}
            disabled={status === "CANCELLING"}
          >
            {status === "CANCELLING" ? "Cancelling…" : cancelLabel}
          </Button>
        ) : null}
      </div>

      <ol className="flex flex-wrap items-center gap-x-4 gap-y-1 text-sm" aria-label="Stages">
        {stages.map((stage, i) => {
          const done = status === "SUCCEEDED" || (currentIndex >= 0 && i < currentIndex);
          const isCurrent = i === currentIndex && !done;
          const failed = isCurrent && (status === "FAILED" || status === "CANCELLED");
          return (
            <li
              key={stage}
              className={cn(
                "flex items-center gap-1.5",
                done && "text-success",
                isCurrent && !failed && "font-medium text-foreground",
                failed && "text-danger",
                !done && !isCurrent && "text-foreground-muted",
              )}
              aria-current={isCurrent ? "step" : undefined}
            >
              {done ? (
                <Check className="size-4" aria-hidden="true" />
              ) : failed ? (
                <X className="size-4" aria-hidden="true" />
              ) : isCurrent && active ? (
                <LoaderCircle className="size-4 animate-spin" aria-hidden="true" />
              ) : (
                <Circle className="size-4" aria-hidden="true" />
              )}
              <span>{stage}</span>
              <span className="sr-only">
                {done ? "(done)" : failed ? "(stopped)" : isCurrent ? "(in progress)" : "(pending)"}
              </span>
            </li>
          );
        })}
      </ol>

      <div
        role="progressbar"
        aria-label={`${title} progress`}
        aria-valuemin={0}
        aria-valuemax={100}
        aria-valuenow={percent ?? undefined}
        className="h-1.5 overflow-hidden rounded-full bg-surface-3"
      >
        <div
          className={cn(
            "h-full rounded-full transition-[width] duration-200",
            status === "FAILED" ? "bg-danger" : "bg-primary",
            percent == null && active && "w-1/3 animate-pulse",
          )}
          style={percent != null ? { width: `${percent}%` } : undefined}
        />
      </div>

      <div className="flex flex-wrap justify-between gap-2 text-sm text-foreground-secondary">
        <span aria-live="polite">{message ?? statusText(status)}</span>
        <span className="tabular-nums">
          {percent != null ? `${percent}% · ` : ""}
          {elapsedMs != null ? `${formatDuration(elapsedMs)} elapsed` : ""}
          {etaMs != null ? ` · about ${formatDuration(etaMs)} left` : ""}
        </span>
      </div>
    </section>
  );
}

function statusText(status: JobProgressStatus): string {
  switch (status) {
    case "QUEUED":
      return "Waiting to start…";
    case "RUNNING":
      return "Working…";
    case "CANCELLING":
      return "Cancelling…";
    case "SUCCEEDED":
      return "Done.";
    case "FAILED":
      return "Failed.";
    case "CANCELLED":
      return "Cancelled.";
    case "INTERRUPTED":
      return "Interrupted when the app stopped.";
  }
}
