"use client";

import {
  ArrowLeft,
  ArrowRight,
  Copy,
  MessageSquare,
  RefreshCw,
  Sparkles,
  Square,
  TriangleAlert,
} from "lucide-react";
import Link from "next/link";
import { usePathname, useSearchParams } from "next/navigation";
import { useEffect, useState } from "react";
import { AiMarkdown, type Cite } from "@/components/markdown/AiMarkdown";
import { ErrorState } from "@/components/common/ErrorState";
import { Button } from "@/components/ui/button";
import { cn } from "@/lib/utils";
import { useTopicLookup } from "@/features/learning/api";
import { requestTarget, targetLabel, type Target } from "./target";
import {
  isActive,
  useGenerationStream,
  type EvidenceRef,
  type RelatedCode,
} from "./useGenerationStream";

export type Depth = "BEGINNER" | "INTERMEDIATE" | "ADVANCED";
const DEPTHS: { value: Depth; label: string }[] = [
  { value: "BEGINNER", label: "Beginner" },
  { value: "INTERMEDIATE", label: "Intermediate" },
  { value: "ADVANCED", label: "Advanced" },
];

/**
 * Explain tab (S5; FR-075–FR-079): depth + Explain, streamed answer with citation chips, related
 * code from the analysis (never generated), sources, limited-evidence and stale banners, and the
 * learning controls (Ask follow-up, Regenerate, Copy). Stop keeps the partial answer (AC-DD-06).
 */
export function ExplainTab({
  projectId,
  target,
  defaultDepth,
  disabledReason,
  onCite,
  onCiteHover,
  onCitedRanges,
  onOpenSymbol,
  onAskFollowUp,
}: {
  projectId: string;
  target: Target | null;
  defaultDepth: Depth;
  /** Why Explain can't run (sensitive file, AI unavailable); shown instead of the button. */
  disabledReason?: string | null;
  onCite: (c: Cite) => void;
  onCiteHover: (c: Cite | null) => void;
  onCitedRanges: (ranges: Cite[]) => void;
  onOpenSymbol: (r: RelatedCode) => void;
  onAskFollowUp: () => void;
}) {
  const [chosenDepth, setDepth] = useState<Depth | null>(null);
  // The learner's level (loaded asynchronously) is the default until they pick a depth.
  const depth = chosenDepth ?? defaultDepth;
  const { state, start, stop, reset } = useGenerationStream();
  const [copied, setCopied] = useState(false);
  const targetKey = target ? JSON.stringify(requestTarget(target)) : "";

  // A new target clears the previous answer.
  useEffect(() => {
    reset();
    onCitedRanges([]);
    // eslint-disable-next-line react-hooks/exhaustive-deps -- only when the target changes
  }, [targetKey]);

  const explain = (regenerate: boolean) => {
    if (!target) return;
    void start(`/api/v1/projects/${projectId}/explanations`, {
      target: requestTarget(target),
      depth,
      regenerate,
    });
  };

  // Cited ranges for the editor once the answer is complete.
  const done = state.done;
  useEffect(() => {
    if (done)
      onCitedRanges(
        done.citations.map((c) => ({
          fileId: c.fileId,
          path: c.path,
          startLine: c.startLine,
          endLine: c.endLine,
        })),
      );
    // eslint-disable-next-line react-hooks/exhaustive-deps -- when the answer completes
  }, [done]);

  // ⌘↵ / Ctrl+Enter runs Explain.
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if (
        (e.metaKey || e.ctrlKey) &&
        e.key === "Enter" &&
        target &&
        !disabledReason &&
        !isActive(state.phase)
      ) {
        e.preventDefault();
        explain(false);
      }
    };
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  });

  if (!target) {
    return (
      <p className="p-4 text-sm text-foreground-secondary">
        Select a file, a symbol in the outline, or lines in the editor to explain them.
      </p>
    );
  }
  const paths = new Map<string, string>();
  for (const e of state.meta?.evidence ?? []) paths.set(e.fileId, e.path);
  for (const c of state.done?.citations ?? []) paths.set(c.fileId, c.path);
  const active = isActive(state.phase);

  return (
    <div className="flex h-full flex-col">
      <div className="flex flex-col gap-3 border-b border-border p-3">
        <div className="text-xs text-foreground-secondary">
          Target{" "}
          <span className="block truncate font-mono text-sm text-foreground">
            {targetLabel(target)}
          </span>
        </div>
        <div
          role="radiogroup"
          aria-label="Explanation depth"
          className="inline-flex w-fit rounded-md border border-border p-0.5 text-xs"
        >
          {DEPTHS.map((d) => (
            <button
              key={d.value}
              type="button"
              role="radio"
              aria-checked={depth === d.value}
              onClick={() => setDepth(d.value)}
              className={cn(
                "rounded px-2 py-1",
                depth === d.value ? "bg-surface-2 font-medium" : "text-foreground-secondary",
              )}
            >
              {d.label}
            </button>
          ))}
        </div>
        {disabledReason ? (
          <p className="text-xs text-foreground-secondary" role="note">
            {disabledReason}
          </p>
        ) : active ? (
          <Button size="sm" variant="secondary" onClick={() => void stop()} className="w-fit">
            <Square aria-hidden="true" /> Stop
          </Button>
        ) : (
          <Button size="sm" onClick={() => explain(false)} className="w-fit">
            <Sparkles aria-hidden="true" /> Explain{" "}
            <kbd className="ml-1 text-[10px] opacity-70">⌘↵</kbd>
          </Button>
        )}
      </div>

      <div className="min-h-0 flex-1 overflow-y-auto p-3" aria-live="polite" aria-busy={active}>
        {state.phase === "connecting" || state.phase === "queued" ? (
          <p className="text-sm text-foreground-secondary">
            {state.phase === "queued"
              ? "Waiting for model (another AI task is running)…"
              : "Starting…"}
          </p>
        ) : null}
        {state.phase === "thinking" && !state.text ? (
          <p className="text-sm text-foreground-secondary">Thinking…</p>
        ) : null}
        {state.phase === "error" && state.error ? (
          <ErrorState
            title="Couldn't explain this"
            error={state.error}
            onRetry={() => explain(false)}
          />
        ) : null}
        {state.meta ? (
          <p className="mb-2 flex flex-wrap items-center gap-1.5 text-xs text-foreground-secondary">
            <Sparkles className="size-3 text-primary" aria-hidden="true" /> AI-generated ·{" "}
            {state.meta.model}
            {state.meta.fallbackUsed ? " (fallback)" : ""}
            {state.meta.cached ? " · saved answer" : ""}
          </p>
        ) : null}
        {state.meta?.limitedEvidence ? (
          <div
            role="note"
            className="mb-3 flex items-start gap-2 rounded-md border border-warning/40 bg-warning-subtle p-2 text-xs"
          >
            <TriangleAlert className="mt-0.5 size-3.5 shrink-0 text-warning" aria-hidden="true" />
            Limited evidence in this project. Treat this answer with caution.
          </div>
        ) : null}
        {state.meta?.cached && state.meta.stale ? (
          <div
            role="note"
            className="mb-3 flex flex-wrap items-center justify-between gap-2 rounded-md border border-border bg-surface-2 p-2 text-xs"
          >
            This saved answer may be outdated (the code, model or prompt changed).
            <Button size="sm" variant="ghost" onClick={() => explain(true)}>
              Regenerate
            </Button>
          </div>
        ) : null}
        {state.text ? (
          <AiMarkdown
            markdown={state.text}
            resolvePath={(id) => paths.get(id)}
            onCite={onCite}
            onCiteHover={onCiteHover}
          />
        ) : null}
        {done?.outcome === "STOPPED" ? (
          <p className="mt-3 flex flex-wrap items-center gap-2 text-xs text-foreground-secondary">
            Stopped.
            <Button size="sm" variant="ghost" onClick={() => explain(true)}>
              Continue generating
            </Button>
          </p>
        ) : null}
        {done?.outcome === "INCOMPLETE" ? (
          <p className="mt-3 text-xs text-foreground-secondary">
            This answer may be incomplete (a section is missing or it was cut off).
          </p>
        ) : null}
        {done && target ? (
          <LearningLinks projectId={projectId} target={target} markdown={done.markdown} />
        ) : null}
        {state.meta && state.meta.relatedCode.length > 0 ? (
          <RelatedList related={state.meta.relatedCode} onOpen={onOpenSymbol} />
        ) : null}
        {state.meta && state.meta.evidence.length > 0 && state.text ? (
          <Sources evidence={state.meta.evidence} onCite={onCite} />
        ) : null}
      </div>

      {done ? (
        <div className="flex flex-wrap gap-1 border-t border-border p-2">
          <Button size="sm" variant="ghost" onClick={onAskFollowUp}>
            <MessageSquare aria-hidden="true" /> Ask follow-up
          </Button>
          <Button size="sm" variant="ghost" onClick={() => explain(true)}>
            <RefreshCw aria-hidden="true" /> Regenerate
          </Button>
          <Button
            size="sm"
            variant="ghost"
            onClick={() => {
              void navigator.clipboard?.writeText(done.markdown.replace(/\{\{cite:[^}]*\}\}/g, ""));
              setCopied(true);
              setTimeout(() => setCopied(false), 1500);
            }}
          >
            <Copy aria-hidden="true" /> {copied ? "Copied" : "Copy"}
          </Button>
        </div>
      ) : null}
    </div>
  );
}

/** "Related code" from deterministic relations, with confidence (FR-076). */
function RelatedList({
  related,
  onOpen,
}: {
  related: RelatedCode[];
  onOpen: (r: RelatedCode) => void;
}) {
  return (
    <section aria-labelledby="related-code" className="mt-4">
      <h3 id="related-code" className="text-sm font-semibold tracking-wide uppercase">
        Related code
      </h3>
      <ul className="mt-1 flex flex-col gap-1 text-sm">
        {related.map((r) => (
          <li key={`${r.symbolId}-${r.relation}-${r.direction}`}>
            <button
              type="button"
              onClick={() => onOpen(r)}
              className="flex w-full items-center gap-1.5 text-left hover:underline"
            >
              {r.direction === "IN" ? (
                <ArrowLeft className="size-3.5 shrink-0" aria-hidden="true" />
              ) : (
                <ArrowRight className="size-3.5 shrink-0" aria-hidden="true" />
              )}
              <span className="text-xs text-foreground-secondary">{relationLabel(r)}</span>
              <span className="truncate font-mono text-xs">{r.name}</span>
              {r.confidence === "NAME_MATCH" ? (
                <span
                  className="rounded bg-surface-2 px-1 text-[10px] text-foreground-secondary"
                  title="Matched by name, not confirmed"
                >
                  inferred
                </span>
              ) : null}
            </button>
          </li>
        ))}
      </ul>
    </section>
  );
}

function relationLabel(r: RelatedCode): string {
  const out: Record<string, string> = {
    CALLS: "Calls",
    INJECTS: "Uses",
    EXTENDS: "Extends",
    IMPLEMENTS: "Implements",
    MAPS_ENTITY: "Maps",
    RENDERS: "Renders",
  };
  const inn: Record<string, string> = {
    CALLS: "Called by",
    INJECTS: "Injected into",
    EXTENDS: "Extended by",
    IMPLEMENTS: "Implemented by",
    RENDERS: "Rendered by",
  };
  return (
    (r.direction === "IN" ? inn[r.relation] : out[r.relation]) ??
    r.relation.toLowerCase().replace(/_/g, " ")
  );
}

function Sources({ evidence, onCite }: { evidence: EvidenceRef[]; onCite: (c: Cite) => void }) {
  return (
    <details className="mt-4 text-xs">
      <summary className="cursor-pointer text-foreground-secondary">
        {evidence.length} source{evidence.length === 1 ? "" : "s"}
      </summary>
      <ul className="mt-1 flex flex-col gap-1">
        {evidence.map((e) => (
          <li key={e.id}>
            <button
              type="button"
              className="text-left hover:underline"
              onClick={() =>
                onCite({
                  fileId: e.fileId,
                  path: e.path,
                  startLine: e.startLine,
                  endLine: e.endLine,
                })
              }
            >
              <span className="font-mono">
                {e.path.slice(e.path.lastIndexOf("/") + 1)}:{e.startLine}–{e.endLine}
              </span>{" "}
              <span className="text-foreground-muted">({e.retrievedVia})</span>
            </button>
          </li>
        ))}
      </ul>
    </details>
  );
}

/** Concept names an explanation lists under "Concepts" (bullets "**Name**: …"). */
export function conceptNames(markdown: string): string[] {
  const m = /^#{1,4}\s*Concepts\s*:?\s*$([\s\S]*?)(?=^#{1,4}\s|$(?![\s\S]))/im.exec(markdown);
  if (!m) return [];
  const names = [...m[1].matchAll(/^\s*[-*]\s+\*\*(.+?)\*\*/gm)].map((x) =>
    x[1].replace(/[:：]$/, "").trim(),
  );
  return [...new Set(names)].slice(0, 8);
}

/**
 * Learning links (P6-16): topics of the active path anchored to this code or teaching a concept the
 * answer names. Each opens the topic on the Learn page with a way back here.
 */
function LearningLinks({
  projectId,
  target,
  markdown,
}: {
  projectId: string;
  target: Target;
  markdown: string;
}) {
  const pathname = usePathname();
  const params = useSearchParams();
  const concepts = conceptNames(markdown);
  const lookup = useTopicLookup(projectId, {
    path: target.path,
    symbolId: target.type === "SYMBOL" ? target.symbolId : undefined,
    concepts,
  });
  const topics = lookup.data ?? [];
  if (topics.length === 0) return null;
  const from = `${pathname}?${params.toString()}`;
  return (
    <section aria-labelledby="learning-links" className="mt-4">
      <h3 id="learning-links" className="text-sm font-semibold tracking-wide uppercase">
        In your learning path
      </h3>
      <ul className="mt-1 flex flex-wrap gap-1.5">
        {topics.map((t) => (
          <li key={t.topicId}>
            <Link
              href={`/projects/${projectId}/learn?topic=${t.topicId}&from=${encodeURIComponent(from)}`}
              className="inline-flex items-center gap-1 rounded-full border border-border px-2 py-0.5 text-xs hover:border-primary"
            >
              {t.title}
              <span className="text-foreground-muted">· {t.moduleTitle}</span>
            </Link>
          </li>
        ))}
      </ul>
    </section>
  );
}
