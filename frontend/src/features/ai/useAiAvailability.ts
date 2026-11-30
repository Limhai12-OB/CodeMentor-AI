"use client";

import { useSyncExternalStore } from "react";
import { useAiStatus, type AiStatus, type TaskType } from "./api";

export type AiAvailabilityState = "checking" | "ready" | "degraded" | "unavailable";

export interface AiAvailability {
  state: AiAvailabilityState;
  status: AiStatus | undefined;
  /** Whether a task can run now: Ollama reachable and the task's model installed. */
  canRun: (task: TaskType) => boolean;
  /** User-facing reason a task can't run (null when it can). */
  reason: (task: TaskType) => string | null;
}

/**
 * Degraded-mode hook (FR-141): AI features ask it whether they can run and why not, so every
 * screen explains unavailability the same way and non-AI features keep working.
 */
export function useAiAvailability(): AiAvailability {
  const query = useAiStatus();
  // Until hydration completes, report "checking" like the server did: the status may already be
  // cached (fetched by the top bar) when a later Suspense boundary hydrates, and rendering it then
  // would not match the server HTML.
  const hydrated = useSyncExternalStore(
    noopSubscribe,
    () => true,
    () => false,
  );
  const status = hydrated ? query.data : undefined;
  const state: AiAvailabilityState = !status
    ? hydrated && query.isError
      ? "unavailable"
      : "checking"
    : status.state === "READY"
      ? "ready"
      : status.state === "DEGRADED"
        ? "degraded"
        : "unavailable";

  const missingFor = (task: TaskType) => status?.missingModels.find((m) => m.task === task);

  const reason = (task: TaskType): string | null => {
    if (state === "checking") return "Checking the local AI…";
    if (!status || !status.ollamaReachable) {
      return "Ollama isn't running. AI explanations and lessons need Ollama. Everything else still works.";
    }
    const missing = missingFor(task);
    // A missing model with an installed fallback still works (the answer discloses the fallback).
    if (!missing || missing.fallbackAvailable) return null;
    return `${missing.model} isn't installed. Install it or choose another model.`;
  };

  return {
    state,
    status,
    canRun: (task) => reason(task) === null,
    reason,
  };
}

const noopSubscribe = () => () => {};
