"use client";

import { useCallback, useEffect, useRef, useState } from "react";
import { API_ORIGIN, ApiError, CLIENT_HEADER, toApiError, type Schemas } from "@/lib/api/client";
import { readSse } from "@/lib/api/sse";

export type EvidenceRef = Schemas["EvidenceRef"];
export type CitationRef = Schemas["CitationRef"];
export type RelatedCode = Schemas["RelatedCode"];

/** `meta` event (API_CONTRACTS §6.3). */
export interface StreamMeta {
  generationId: string | null;
  model: string;
  fallbackUsed: boolean;
  taskType: string;
  evidence: EvidenceRef[];
  relatedCode: RelatedCode[];
  limitedEvidence: boolean;
  cached: boolean;
  stale?: boolean;
  userMessageId?: string;
}

/** `done` event. */
export interface StreamDone {
  id: string;
  markdown: string;
  citations: CitationRef[];
  outcome: "OK" | "STOPPED" | "INCOMPLETE";
  stats?: {
    inputTokens?: number;
    outputTokens?: number;
    totalMs?: number;
    firstContentMs?: number;
  };
}

export type StreamPhase =
  "idle" | "connecting" | "queued" | "thinking" | "streaming" | "done" | "error";

export interface StreamState {
  phase: StreamPhase;
  meta: StreamMeta | null;
  /** Text so far (citation markers already validated by the server). */
  text: string;
  done: StreamDone | null;
  error: ApiError | null;
  /** The model is being loaded into memory (cold start, E7) until its first token arrives. */
  loadingModel: string | null;
}

const INITIAL: StreamState = {
  phase: "idle",
  meta: null,
  text: "",
  done: null,
  error: null,
  loadingModel: null,
};

/**
 * Status line for a stream that hasn't produced text yet (S10 E7/E8), or null to use the screen's
 * own wording.
 */
export function waitingMessage(s: StreamState): string | null {
  if (s.phase === "queued") return "Waiting for the model (another AI task is running)…";
  if (s.loadingModel)
    return `Loading ${s.loadingModel} into memory… this can take up to 30 s the first time.`;
  return null;
}

/**
 * Runs one streamed generation (INTERACTION_SPECIFICATION §8.1): POST with SSE, `queue` → `meta` →
 * `thinking`/`delta` → `done`/`error`. `stop()` cancels on the server (Stop keeps the partial
 * answer, AC-DD-06) and then closes the connection; unmounting closes it too (which also cancels).
 */
export function useGenerationStream() {
  const [state, setState] = useState<StreamState>(INITIAL);
  const controller = useRef<AbortController | null>(null);
  const generationId = useRef<string | null>(null);

  useEffect(() => () => controller.current?.abort(), []);

  const start = useCallback(async (path: string, body: unknown) => {
    controller.current?.abort();
    const abort = new AbortController();
    controller.current = abort;
    generationId.current = null;
    setState({ ...INITIAL, phase: "connecting" });
    let response: Response;
    try {
      response = await fetch(`${API_ORIGIN}${path}`, {
        method: "POST",
        headers: {
          "Content-Type": "application/json",
          Accept: "text/event-stream",
          [CLIENT_HEADER]: "web",
        },
        body: JSON.stringify(body),
        signal: abort.signal,
      });
    } catch (e) {
      if (abort.signal.aborted) return;
      setState((s) => ({
        ...s,
        phase: "error",
        error: new ApiError(0, { detail: "Can't reach the CodeMentor backend." }),
      }));
      void e;
      return;
    }
    if (!response.ok || !response.body) {
      const problem = await response.json().catch(() => undefined);
      const error = await toApiError(response, problem);
      setState((s) => ({ ...s, phase: "error", error }));
      return;
    }
    try {
      await readSse(response.body, (event) => {
        if (!event.data) return;
        let data: unknown;
        try {
          data = JSON.parse(event.data);
        } catch {
          return;
        }
        setState((s) => reduce(s, event.event, data));
        if (event.event === "meta") generationId.current = (data as StreamMeta).generationId;
      });
    } catch {
      if (abort.signal.aborted) return;
      setState((s) =>
        s.phase === "done" || s.phase === "error"
          ? s
          : {
              ...s,
              phase: "error",
              error: new ApiError(0, { detail: "The connection was interrupted." }),
            },
      );
      return;
    }
    // The stream ended without done/error (e.g. server restarted).
    setState((s) =>
      s.phase === "done" || s.phase === "error"
        ? s
        : {
            ...s,
            phase: "error",
            error: new ApiError(0, { detail: "The answer ended unexpectedly." }),
          },
    );
  }, []);

  /** Stop: cancel on the server; the `done` (STOPPED) event then arrives with the partial text. */
  const stop = useCallback(async () => {
    const id = generationId.current;
    if (id) {
      try {
        await fetch(`${API_ORIGIN}/api/v1/generations/${id}/cancel`, {
          method: "POST",
          headers: { [CLIENT_HEADER]: "web" },
        });
        return;
      } catch {
        // fall through: closing the connection cancels too
      }
    }
    controller.current?.abort();
    setState((s) => ({
      ...s,
      phase: "done",
      done: s.done ?? { id: "", markdown: s.text, citations: [], outcome: "STOPPED" },
    }));
  }, []);

  const reset = useCallback(() => {
    controller.current?.abort();
    setState(INITIAL);
  }, []);

  return { state, start, stop, reset };
}

export function reduce(s: StreamState, event: string, data: unknown): StreamState {
  switch (event) {
    case "queue":
      return { ...s, phase: "queued" };
    case "loading":
      return { ...s, loadingModel: (data as { model?: string }).model ?? null };
    case "meta":
      return {
        ...s,
        meta: data as StreamMeta,
        phase: s.phase === "streaming" ? s.phase : "thinking",
      };
    case "thinking":
      return s.text ? s : { ...s, phase: "thinking", loadingModel: null };
    case "delta":
      return {
        ...s,
        phase: "streaming",
        loadingModel: null,
        text: s.text + ((data as { text?: string }).text ?? ""),
      };
    case "done": {
      const done = data as StreamDone;
      return { ...s, phase: "done", done, text: done.markdown, loadingModel: null };
    }
    case "error": {
      const p = data as Record<string, unknown>;
      return {
        ...s,
        phase: "error",
        loadingModel: null,
        error: new ApiError(Number(p.status ?? 500), p as never),
      };
    }
    default:
      return s;
  }
}

export function isActive(phase: StreamPhase): boolean {
  return (
    phase === "connecting" || phase === "queued" || phase === "thinking" || phase === "streaming"
  );
}
