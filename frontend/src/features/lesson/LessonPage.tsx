"use client";

import {
  ArrowLeft,
  ArrowRight,
  Check,
  CheckCircle2,
  ChevronDown,
  ClipboardCheck,
  FileCode2,
  MessageSquare,
  RefreshCw,
  Sparkles,
  Square,
  TriangleAlert,
} from "lucide-react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { useEffect, useMemo, useRef, useState } from "react";
import { AiMarkdown, type Cite } from "@/components/markdown/AiMarkdown";
import { ErrorState } from "@/components/common/ErrorState";
import { Button } from "@/components/ui/button";
import { Skeleton } from "@/components/ui/skeleton";
import { cn } from "@/lib/utils";
import { useAiAvailability } from "@/features/ai/useAiAvailability";
import { codeHref } from "@/features/code/target";
import { isActive, useGenerationStream } from "@/features/code/useGenerationStream";
import {
  useActivePath,
  useSetTopicStatus,
  useTopic,
  type TopicStatus,
} from "@/features/learning/api";
import { useCompleteLesson, useLesson, useLessonViewed, useRefreshLesson } from "./api";

const STATUS: Record<string, string> = {
  NOT_STARTED: "Not started",
  IN_PROGRESS: "In progress",
  COMPLETED: "Completed",
  SKIPPED: "Skipped",
};
const DEPTHS = ["BEGINNER", "INTERMEDIATE", "ADVANCED"] as const;
type Depth = (typeof DEPTHS)[number];

/** Removes the "Check yourself" section: it's shown as interactive self-checks instead. */
export function withoutChecks(markdown: string): string {
  return markdown
    .replace(
      /^#{1,4}\s*(check yourself|knowledge checks?|self-check|quick check)\b[\s\S]*?(?=^#{1,4}\s|(?![\s\S]))/im,
      "",
    )
    .trimEnd();
}

/** Headings of the lesson for the on-page navigation. */
export function headings(markdown: string): { id: string; text: string }[] {
  return [...markdown.matchAll(/^#{1,3}\s+(.+?)\s*:?\s*$/gm)].map((m) => ({
    id: slug(m[1]),
    text: m[1].replace(/[*_`]/g, ""),
  }));
}

function slug(text: string): string {
  return (
    "lesson-" +
    text
      .toLowerCase()
      .replace(/[^a-z0-9]+/g, "-")
      .replace(/(^-|-$)/g, "")
  );
}

/**
 * S6 Lesson (FR-059, FR-060; LESSON_GENERATION §4): generated from the topic's own code with
 * verbatim excerpts; opening it marks the topic in progress; a new version replaces the old one
 * only when it succeeds, and the old lesson stays visible meanwhile.
 */
export function LessonPage({ projectId, topicId }: { projectId: string; topicId: string }) {
  const router = useRouter();
  const topic = useTopic(topicId);
  const lesson = useLesson(topicId);
  const path = useActivePath(projectId);
  const viewed = useLessonViewed(projectId, topicId);
  const complete = useCompleteLesson(projectId, topicId);
  const setStatus = useSetTopicStatus(projectId);
  const refresh = useRefreshLesson(projectId, topicId);
  const ai = useAiAvailability();
  const reason = ai.reason("LESSON_GENERATION");
  const { state, start, stop } = useGenerationStream();
  const [undo, setUndo] = useState<TopicStatus | null>(null);
  const started = useRef(false);
  const readOnly = topic.data?.readOnly ?? false;

  // Opening the lesson marks the topic in progress (once).
  const markViewed = viewed.mutate;
  useEffect(() => {
    if (topic.data && !readOnly && !started.current) {
      started.current = true;
      markViewed();
    }
  }, [topic.data, readOnly, markViewed]);

  const generate = (opts: { depth?: Depth; regenerate: boolean }) =>
    void start(`/api/v1/topics/${topicId}/lesson`, {
      depth: opts.depth,
      regenerate: opts.regenerate,
    });

  // Not generated yet → generate when AI can run (S6 states).
  const autoStarted = useRef(false);
  useEffect(() => {
    if (
      lesson.data === null &&
      !readOnly &&
      !reason &&
      ai.state !== "checking" &&
      !autoStarted.current
    ) {
      autoStarted.current = true;
      generate({ regenerate: false });
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps -- once per page
  }, [lesson.data, readOnly, reason, ai.state]);

  useEffect(() => {
    if (state.phase === "done" && state.done?.outcome === "OK") refresh();
    // eslint-disable-next-line react-hooks/exhaustive-deps -- when a generation completes
  }, [state.phase, state.done]);

  const ordered = useMemo(
    () =>
      (path.data?.modules ?? []).flatMap((m) =>
        m.topics.map((t) => ({ ...t, moduleTitle: m.title })),
      ),
    [path.data],
  );
  const index = ordered.findIndex((t) => t.id === topicId);
  const prev = index > 0 ? ordered[index - 1] : null;
  const next = index >= 0 && index < ordered.length - 1 ? ordered[index + 1] : null;
  const moduleTitle = index >= 0 ? ordered[index].moduleTitle : null;

  if (topic.isPending) return <Skeleton className="m-6 h-96" />;
  if (topic.isError)
    return <ErrorState error={topic.error} onRetry={() => void topic.refetch()} className="m-6" />;
  const t = topic.data;
  const saved = lesson.data ?? null;
  const streaming = isActive(state.phase);
  const regenerating = streaming && saved !== null;
  // While regenerating, the existing lesson stays visible (S6 states).
  const showStream =
    !regenerating && (streaming || (state.phase === "done" && state.done?.outcome !== "OK"));
  const markdown = showStream ? state.text : (saved?.markdown ?? "");
  const paths = new Map<string, string>();
  for (const r of saved?.references ?? []) paths.set(r.fileId, r.path);
  for (const e of state.meta?.evidence ?? []) paths.set(e.fileId, e.path);
  const body = withoutChecks(markdown);
  const sections = headings(body);
  const onCite = (c: Cite) =>
    router.push(codeHref(projectId, { path: c.path, startLine: c.startLine, endLine: c.endLine }));
  const depth = (saved?.depth as Depth | undefined) ?? "INTERMEDIATE";
  const depthIndex = DEPTHS.indexOf(depth);

  return (
    <div className="mx-auto flex w-full max-w-[1200px] flex-col gap-4 px-4 py-6 pb-24 sm:px-6">
      <nav aria-label="Breadcrumb" className="text-xs text-foreground-secondary">
        <Link href={`/projects/${projectId}/learn`} className="hover:underline">
          Learning path
        </Link>
        {moduleTitle ? ` › ${moduleTitle}` : ""} › {t.title}
      </nav>
      <header className="flex flex-col gap-2">
        <h1 className="text-2xl font-semibold">{t.title}</h1>
        <p className="flex flex-wrap items-center gap-2 text-sm text-foreground-secondary">
          {t.difficulty.toLowerCase()} · ~{t.estMinutes} min · {STATUS[t.status]}
          {saved ? (
            <span className="inline-flex items-center gap-1">
              · <Sparkles className="size-3 text-primary" aria-hidden="true" /> AI-generated ·{" "}
              {saved.model} · version {saved.version}
              {saved.stale ? " · may be outdated" : ""}
            </span>
          ) : null}
        </p>
        {readOnly ? (
          <p className="text-xs text-foreground-secondary">
            This topic belongs to an archived path and is read-only.
          </p>
        ) : null}
      </header>

      <div className="grid gap-6 lg:grid-cols-[1fr_260px]">
        <article aria-label="Lesson" className="flex min-w-0 flex-col gap-4">
          <section
            aria-labelledby="objectives"
            className="rounded-lg border border-border bg-surface-1 p-4"
          >
            <h2
              id="objectives"
              className="text-xs font-semibold tracking-wide text-foreground-secondary uppercase"
            >
              You will be able to
            </h2>
            <ul className="mt-2 list-disc pl-5 text-sm">
              {t.objectives.map((o) => (
                <li key={o}>{o}</li>
              ))}
            </ul>
          </section>
          {t.prerequisites.length > 0 ? (
            <p className="flex flex-wrap items-center gap-2 text-sm">
              <span className="text-foreground-secondary">Before you start:</span>
              {t.prerequisites.map((p) => (
                <Link
                  key={p.id}
                  href={`/projects/${projectId}/learn/topics/${p.id}`}
                  className="inline-flex items-center gap-1 rounded-full border border-border px-2 py-0.5 text-xs hover:border-primary"
                >
                  {p.status === "COMPLETED" ? (
                    <Check className="size-3 text-success" aria-hidden="true" />
                  ) : null}
                  {p.title}
                  {p.status !== "COMPLETED" && p.status !== "SKIPPED" ? (
                    <span className="text-foreground-muted">(review first?)</span>
                  ) : null}
                </Link>
              ))}
            </p>
          ) : null}

          {regenerating ? (
            <div
              role="status"
              className="flex flex-wrap items-center justify-between gap-2 rounded-md border border-border bg-surface-2 p-2 text-sm"
            >
              Generating a new version… The current lesson stays until it&apos;s ready.
              <Button size="sm" variant="ghost" onClick={() => void stop()}>
                <Square aria-hidden="true" /> Cancel
              </Button>
            </div>
          ) : null}
          {state.phase === "error" && state.error ? (
            <div
              role="alert"
              className="flex items-start gap-2 rounded-lg border border-danger/40 bg-danger-subtle p-3 text-sm"
            >
              <TriangleAlert className="mt-0.5 size-4 shrink-0 text-danger" aria-hidden="true" />
              <div className="flex-1">
                <p className="font-semibold">Couldn&apos;t generate the lesson</p>
                <p>{state.error.detail}</p>
                {state.error.hint ? (
                  <p className="text-foreground-secondary">{state.error.hint}</p>
                ) : null}
                {saved ? (
                  <p className="text-foreground-secondary">Your previous lesson is kept.</p>
                ) : null}
              </div>
              <Button
                size="sm"
                variant="secondary"
                onClick={() => generate({ regenerate: saved !== null })}
              >
                Retry
              </Button>
            </div>
          ) : null}

          {lesson.isPending ? <Skeleton className="h-64" /> : null}
          {!saved && !showStream && !lesson.isPending && state.phase !== "error" ? (
            reason ? (
              <Unavailable reason={reason} anchors={t.anchors} projectId={projectId} />
            ) : readOnly ? (
              <p className="text-sm text-foreground-secondary">
                No lesson was generated for this topic before the path was archived.
              </p>
            ) : null
          ) : null}
          {showStream && !state.text ? (
            <div role="status" className="flex flex-col gap-3">
              <p className="text-sm text-foreground-secondary">
                {state.phase === "queued"
                  ? "Waiting for the model (another AI task is running)…"
                  : "Generating your lesson from your project's code…"}
              </p>
              <Skeleton className="h-5 w-1/3" />
              <Skeleton className="h-20" />
              <Skeleton className="h-5 w-1/4" />
              <Skeleton className="h-28" />
              <Button size="sm" variant="ghost" className="w-fit" onClick={() => void stop()}>
                <Square aria-hidden="true" /> Cancel
              </Button>
            </div>
          ) : null}
          {body ? (
            <div aria-live={showStream ? "polite" : undefined}>
              <LessonBody markdown={body} resolvePath={(id) => paths.get(id)} onCite={onCite} />
            </div>
          ) : null}
          {!showStream && saved && saved.sections.knowledgeChecks.length > 0 ? (
            <Checks checks={saved.sections.knowledgeChecks} />
          ) : null}
          {state.done?.outcome === "STOPPED" && !saved ? (
            <p className="text-sm text-foreground-secondary">Generation cancelled.</p>
          ) : null}
        </article>

        <aside
          aria-label="Lesson tools"
          className="flex flex-col gap-4 text-sm lg:sticky lg:top-4 lg:self-start"
        >
          {sections.length > 0 ? (
            <nav aria-label="On this page">
              <h2 className="text-xs font-semibold text-foreground-secondary uppercase">
                On this page
              </h2>
              <ul className="mt-1 flex flex-col gap-0.5">
                {sections.map((h) => (
                  <li key={h.id}>
                    <a href={`#${h.id}`} className="hover:underline">
                      {h.text}
                    </a>
                  </li>
                ))}
                {saved && saved.sections.knowledgeChecks.length > 0 ? (
                  <li>
                    <a href="#lesson-check-yourself" className="hover:underline">
                      Check yourself
                    </a>
                  </li>
                ) : null}
              </ul>
            </nav>
          ) : null}
          {saved && saved.references.length > 0 ? (
            <section aria-labelledby="sources">
              <h2
                id="sources"
                className="text-xs font-semibold text-foreground-secondary uppercase"
              >
                Sources ({uniqueRefs(saved.references).length})
              </h2>
              <ul className="mt-1 flex flex-col gap-0.5">
                {uniqueRefs(saved.references).map((r) => (
                  <li key={`${r.path}:${r.startLine}`}>
                    <Link
                      href={codeHref(projectId, {
                        path: r.path,
                        startLine: r.startLine,
                        endLine: r.endLine,
                      })}
                      className="inline-flex items-center gap-1 font-mono text-xs hover:underline"
                    >
                      <FileCode2 className="size-3" aria-hidden="true" />
                      {r.path.slice(r.path.lastIndexOf("/") + 1)}:{r.startLine}–{r.endLine}
                    </Link>
                  </li>
                ))}
              </ul>
            </section>
          ) : null}
          <div className="flex flex-col gap-2">
            {!readOnly ? (
              <Button asChild variant="secondary" size="sm">
                <Link href={`/projects/${projectId}/practice#topic-${topicId}`}>
                  <ClipboardCheck aria-hidden="true" /> Take a quiz
                </Link>
              </Button>
            ) : null}
            <Button asChild variant="secondary" size="sm">
              <Link href={`/projects/${projectId}/tutor`}>
                <MessageSquare aria-hidden="true" /> Ask the tutor
              </Link>
            </Button>
            {saved && !readOnly && !reason ? (
              <>
                <Button
                  variant="ghost"
                  size="sm"
                  disabled={streaming}
                  onClick={() => generate({ regenerate: true, depth })}
                >
                  <RefreshCw aria-hidden="true" /> Regenerate lesson
                </Button>
                <div role="group" aria-label="Explanation depth" className="flex gap-1">
                  <Button
                    variant="ghost"
                    size="sm"
                    disabled={streaming || depthIndex === 0}
                    onClick={() => generate({ regenerate: true, depth: DEPTHS[depthIndex - 1] })}
                  >
                    Simpler
                  </Button>
                  <Button
                    variant="ghost"
                    size="sm"
                    disabled={streaming || depthIndex === DEPTHS.length - 1}
                    onClick={() => generate({ regenerate: true, depth: DEPTHS[depthIndex + 1] })}
                  >
                    Deeper
                  </Button>
                </div>
              </>
            ) : null}
          </div>
        </aside>
      </div>

      <footer className="fixed inset-x-0 bottom-0 z-10 border-t border-border bg-surface-1/95 backdrop-blur">
        <nav
          aria-label="Topic navigation"
          className="mx-auto flex max-w-[1200px] flex-wrap items-center justify-between gap-2 px-4 py-2 sm:px-6"
        >
          {prev ? (
            <Link
              href={`/projects/${projectId}/learn/topics/${prev.id}`}
              className="inline-flex items-center gap-1 text-sm hover:underline"
            >
              <ArrowLeft className="size-4" aria-hidden="true" /> {prev.title}
            </Link>
          ) : (
            <span />
          )}
          <div className="flex items-center gap-2">
            {undo ? (
              <span role="status" className="flex items-center gap-2 text-xs">
                Marked complete.
                <button
                  type="button"
                  className="text-primary underline underline-offset-2"
                  onClick={() => {
                    setStatus.mutate({ topicId, status: undo }, { onSuccess: refresh });
                    setUndo(null);
                  }}
                >
                  Undo
                </button>
              </span>
            ) : null}
            {!readOnly && t.status !== "COMPLETED" ? (
              <Button
                size="sm"
                disabled={complete.isPending}
                onClick={() => {
                  const previous = t.status === "NOT_STARTED" ? "IN_PROGRESS" : t.status;
                  complete.mutate(undefined, { onSuccess: () => setUndo(previous) });
                }}
              >
                <CheckCircle2 aria-hidden="true" /> Mark complete
              </Button>
            ) : t.status === "COMPLETED" ? (
              <span className="inline-flex items-center gap-1 text-sm text-success">
                <Check className="size-4" aria-hidden="true" /> Completed
              </span>
            ) : null}
          </div>
          {next ? (
            <Link
              href={`/projects/${projectId}/learn/topics/${next.id}`}
              className="inline-flex items-center gap-1 text-sm hover:underline"
            >
              {next.title} <ArrowRight className="size-4" aria-hidden="true" />
            </Link>
          ) : (
            <span />
          )}
        </nav>
      </footer>
    </div>
  );
}

/** Lesson markdown with heading anchors for the on-page navigation. */
function LessonBody({
  markdown,
  resolvePath,
  onCite,
}: {
  markdown: string;
  resolvePath: (id: string) => string | undefined;
  onCite: (c: Cite) => void;
}) {
  // Split on headings so each section gets an anchor id; content renders through the sanitised renderer.
  const parts = markdown.split(/^(?=#{1,3}\s)/m);
  return (
    <div className="flex flex-col gap-4">
      {parts.map((part, i) => {
        const m = /^#{1,3}\s+(.+?)\s*:?\s*$/m.exec(part);
        const text = m ? m[1].replace(/[*_`]/g, "") : null;
        const rest = m ? part.slice(m[0].length) : part;
        const analogy = text ? /analogy/i.test(text) : false;
        return (
          <section
            key={i}
            aria-labelledby={text ? slug(text) : undefined}
            className={cn(analogy && "border-l-2 border-border pl-3 text-foreground-secondary")}
          >
            {text ? (
              <h2 id={slug(text)} className="mb-2 scroll-mt-4 text-lg font-semibold">
                {text}
              </h2>
            ) : null}
            <AiMarkdown markdown={rest} resolvePath={resolvePath} onCite={onCite} />
          </section>
        );
      })}
    </div>
  );
}

/** Ungraded self-checks: reveal the answer (S6 "Check yourself"). */
function Checks({ checks }: { checks: { question: string; answer: string }[] }) {
  return (
    <section
      aria-labelledby="lesson-check-yourself"
      className="rounded-lg border border-border bg-surface-1 p-4"
    >
      <h2 id="lesson-check-yourself" className="text-lg font-semibold">
        Check yourself
      </h2>
      <ul className="mt-2 flex flex-col gap-2">
        {checks.map((c) => (
          <li key={c.question}>
            <details className="group">
              <summary className="flex cursor-pointer list-none items-center gap-2 text-sm">
                <ChevronDown
                  className="size-4 transition-transform group-open:rotate-180"
                  aria-hidden="true"
                />
                {c.question}
                <span className="ml-auto text-xs text-primary group-open:hidden">
                  Reveal answer
                </span>
              </summary>
              <p className="mt-1 pl-6 text-sm text-foreground-secondary">
                {c.answer.replace(/\s*\[E\d+[^\]]*\]/g, "").trim()}
              </p>
            </details>
          </li>
        ))}
      </ul>
    </section>
  );
}

/** AI unavailable and no lesson yet: objectives above plus the deterministic anchors (S6). */
function Unavailable({
  reason,
  anchors,
  projectId,
}: {
  reason: string;
  anchors: { path: string; startLine: number; endLine: number; valid: boolean }[];
  projectId: string;
}) {
  return (
    <div role="note" className="rounded-lg border border-border bg-surface-2 p-4 text-sm">
      <p className="font-semibold">The lesson can&apos;t be generated right now</p>
      <p className="text-foreground-secondary">{reason}</p>
      {anchors.some((a) => a.valid) ? (
        <>
          <p className="mt-2">Meanwhile, this topic is about this code:</p>
          <ul className="mt-1 flex flex-col gap-0.5">
            {anchors
              .filter((a) => a.valid)
              .map((a) => (
                <li key={`${a.path}:${a.startLine}`}>
                  <Link
                    href={codeHref(projectId, {
                      path: a.path,
                      startLine: a.startLine,
                      endLine: a.endLine,
                    })}
                    className="font-mono text-xs text-primary underline underline-offset-2"
                  >
                    {a.path.slice(a.path.lastIndexOf("/") + 1)}:{a.startLine}–{a.endLine}
                  </Link>
                </li>
              ))}
          </ul>
        </>
      ) : null}
    </div>
  );
}

function uniqueRefs<T extends { path: string; startLine: number; endLine: number }>(
  refs: T[],
): T[] {
  const seen = new Set<string>();
  return refs.filter((r) => {
    const k = `${r.path}:${r.startLine}-${r.endLine}`;
    if (seen.has(k)) return false;
    seen.add(k);
    return true;
  });
}
