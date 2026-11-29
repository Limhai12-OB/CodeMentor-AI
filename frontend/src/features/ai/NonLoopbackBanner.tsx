"use client";

import { TriangleAlert } from "lucide-react";
import Link from "next/link";
import { useAiStatus } from "./api";

/**
 * Persistent warning while Ollama is configured on another computer (SCREEN_SPECIFICATION.md S0,
 * SECURITY_ARCHITECTURE §11): code and prompts leave this machine. Not dismissible.
 */
export function NonLoopbackBanner() {
  const status = useAiStatus();
  if (!status.data || status.data.isLoopback) return null;
  return (
    <div
      role="alert"
      className="flex flex-wrap items-center gap-3 border-b border-warning/40 bg-warning-subtle px-4 py-2 text-sm"
    >
      <TriangleAlert className="size-4 shrink-0 text-warning" aria-hidden="true" />
      <p className="min-w-0 flex-1 text-foreground">
        <span className="font-semibold">AI requests leave this computer.</span>{" "}
        <span className="text-foreground-secondary">
          Code and prompts are sent to Ollama at {status.data.baseUrl}.
        </span>
      </p>
      <Link href="/settings/ai" className="text-sm font-medium text-primary hover:underline">
        Change in AI settings
      </Link>
    </div>
  );
}
