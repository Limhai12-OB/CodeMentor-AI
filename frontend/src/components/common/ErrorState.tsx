"use client";

import { CircleAlert, RotateCw } from "lucide-react";
import { ApiError } from "@/lib/api/client";
import { Button } from "@/components/ui/button";
import { cn } from "@/lib/utils";

interface ErrorStateProps {
  title?: string;
  error: unknown;
  onRetry?: () => void;
  retrying?: boolean;
  className?: string;
}

/**
 * Standard error state (DESIGN_SYSTEM §3.2, NFR-061): what happened, what to do, retry when it is
 * safe, and collapsed details with the correlation ID for troubleshooting.
 */
export function ErrorState({
  title = "Something went wrong",
  error,
  onRetry,
  retrying,
  className,
}: ErrorStateProps) {
  const apiError = error instanceof ApiError ? error : undefined;
  const detail =
    apiError?.detail ?? (error instanceof Error ? error.message : "An unexpected error occurred.");
  return (
    <div
      role="alert"
      className={cn(
        "flex flex-col gap-3 rounded-lg border border-danger/40 bg-danger-subtle p-4",
        className,
      )}
    >
      <div className="flex items-start gap-3">
        <CircleAlert className="mt-0.5 size-5 shrink-0 text-danger" aria-hidden="true" />
        <div className="min-w-0 space-y-1">
          <p className="font-semibold text-foreground">{title}</p>
          <p className="text-foreground-secondary">{detail}</p>
          {apiError?.hint ? <p className="text-foreground-secondary">{apiError.hint}</p> : null}
        </div>
      </div>
      <div className="flex flex-wrap items-center gap-3 pl-8">
        {onRetry ? (
          <Button variant="secondary" size="sm" onClick={onRetry} loading={retrying}>
            {!retrying ? <RotateCw aria-hidden="true" /> : null}
            Try again
          </Button>
        ) : null}
        {apiError ? (
          <details className="text-sm text-foreground-muted">
            <summary className="cursor-pointer select-none">Details</summary>
            <dl className="mt-1 grid grid-cols-[auto_1fr] gap-x-3 font-mono text-xs">
              <dt>Code</dt>
              <dd>{apiError.code}</dd>
              {apiError.status ? (
                <>
                  <dt>Status</dt>
                  <dd>{apiError.status}</dd>
                </>
              ) : null}
              {apiError.correlationId ? (
                <>
                  <dt>Correlation ID</dt>
                  <dd className="break-all">{apiError.correlationId}</dd>
                </>
              ) : null}
            </dl>
          </details>
        ) : null}
      </div>
    </div>
  );
}
