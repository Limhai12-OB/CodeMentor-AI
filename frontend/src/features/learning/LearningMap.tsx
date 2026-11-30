"use client";

import {
  BookOpen,
  ClipboardCheck,
  Check,
  ChevronDown,
  ChevronRight,
  Circle,
  CircleDashed,
  CircleSlash,
  LockOpen,
  Star,
} from "lucide-react";
import Link from "next/link";
import { useMemo, useState, useSyncExternalStore } from "react";
import { ErrorState } from "@/components/common/ErrorState";
import { Button } from "@/components/ui/button";
import { Skeleton } from "@/components/ui/skeleton";
import { cn } from "@/lib/utils";
import { codeHref } from "@/features/search/links";
import {
  useSetTopicStatus,
  useTopic,
  type PathDetail,
  type TopicStatus,
  type TopicSummary,
} from "./api";
import { useLessons } from "@/features/lesson/api";

const STATUS_LABEL: Record<TopicStatus, string> = {
  NOT_STARTED: "Not started",
  IN_PROGRESS: "In progress",
  COMPLETED: "Completed",
  SKIPPED: "Skipped",
};
const DIFFICULTY: Record<string, number> = { BEGINNER: 1, INTERMEDIATE: 2, ADVANCED: 3 };

function StatusIcon({ status }: { status: TopicStatus }) {
  const cls = "size-4 shrink-0";
  if (status === "COMPLETED")
    return <Check className={cn(cls, "text-success")} aria-hidden="true" />;
  if (status === "IN_PROGRESS")
    return <CircleDashed className={cn(cls, "text-primary")} aria-hidden="true" />;
  if (status === "SKIPPED")
    return <CircleSlash className={cn(cls, "text-foreground-muted")} aria-hidden="true" />;
  return <Circle className={cn(cls, "text-foreground-muted")} aria-hidden="true" />;
}

function DifficultyBars({ level }: { level: string }) {
  const n = DIFFICULTY[level] ?? 1;
  return (
    <span
      className="inline-flex gap-0.5"
      aria-label={`Difficulty: ${level.toLowerCase()}`}
      role="img"
    >
      {[1, 2, 3].map((i) => (
        <span
          key={i}
          className={cn("h-2 w-1 rounded-sm", i <= n ? "bg-primary" : "bg-surface-2")}
        />
      ))}
    </span>
  );
}

/** List view by default below `lg` (S4); the map stays available. */
function useWide(): boolean {
  return useSyncExternalStore(
    (cb) => {
      const m = window.matchMedia("(min-width: 1024px)");
      m.addEventListener("change", cb);
      return () => m.removeEventListener("change", cb);
    },
    () => window.matchMedia("(min-width: 1024px)").matches,
    () => true,
  );
}

/**
 * Learning Map (S4; INTERACTION_SPECIFICATION §5.1): modules as lanes, topics as ordered nodes.
 * Prerequisites are highlighted on hover/focus (not drawn as a graph); topics with open
 * prerequisites are advisory, never locked. Map | List toggle; details panel on the right.
 */
export function LearningMap({
  projectId,
  path,
  readOnly,
  initialTopicId,
}: {
  projectId: string;
  path: PathDetail;
  readOnly: boolean;
  /** A topic to open first (a learning link from the Code workspace, P6-16). */
  initialTopicId?: string | null;
}) {
  const wide = useWide();
  const [view, setView] = useState<"MAP" | "LIST" | "LESSONS" | null>(null);
  const effective = view ?? (wide ? "MAP" : "LIST");
  const [selected, setSelected] = useState<string | null>(
    (initialTopicId && path.modules.some((m) => m.topics.some((t) => t.id === initialTopicId))
      ? initialTopicId
      : null) ??
      path.recommendedTopicId ??
      path.modules[0]?.topics[0]?.id ??
      null,
  );
  const [hovered, setHovered] = useState<string | null>(null);
  const [collapsed, setCollapsed] = useState<Set<string>>(new Set());
  const topics = useMemo(() => path.modules.flatMap((m) => m.topics), [path]);
  const byId = useMemo(() => new Map(topics.map((t) => [t.id, t])), [topics]);
  const focus = hovered ?? null;
  const related = useMemo(() => {
    if (!focus) return null;
    const t = byId.get(focus);
    return new Set([focus, ...(t?.prerequisiteIds ?? [])]);
  }, [focus, byId]);
  const recommended = path.recommendedTopicId ? byId.get(path.recommendedTopicId) : undefined;
  const recommendedModule = recommended
    ? path.modules.findIndex((m) => m.id === recommended.moduleId) + 1
    : 0;

  return (
    <div className="flex flex-col gap-4">
      {recommended && !readOnly ? (
        <div
          role="status"
          className="flex flex-wrap items-center justify-between gap-2 rounded-lg border border-primary/40 bg-primary/5 px-3 py-2 text-sm"
        >
          <span className="flex items-center gap-2">
            <Star className="size-4 text-primary" aria-hidden="true" />
            Recommended next: <strong>{recommended.title}</strong> (Module {recommendedModule})
            {recommended.prerequisiteIds.length ? " — you finished its prerequisites" : ""}
          </span>
          <Button size="sm" variant="outline" onClick={() => setSelected(recommended.id)}>
            Show topic
          </Button>
        </div>
      ) : null}

      <div className="flex justify-end">
        <div
          role="group"
          aria-label="Learning map view"
          className="inline-flex rounded-md border border-border p-0.5 text-xs"
        >
          {(["MAP", "LIST", "LESSONS"] as const).map((v) => (
            <button
              key={v}
              type="button"
              aria-pressed={effective === v}
              onClick={() => setView(v)}
              className={cn(
                "rounded px-2.5 py-1",
                effective === v ? "bg-surface-2 font-medium" : "text-foreground-secondary",
              )}
            >
              {v === "MAP" ? "Map" : v === "LIST" ? "List" : "Lessons"}
            </button>
          ))}
        </div>
      </div>

      <div className="grid gap-4 lg:grid-cols-[1fr_320px]">
        <div className="flex min-w-0 flex-col gap-3">
          {effective === "LESSONS" ? (
            <LessonsList projectId={projectId} readOnly={readOnly} />
          ) : null}
          {effective !== "LESSONS" &&
            path.modules.map((m, mi) => {
              const isCollapsed = collapsed.has(m.id);
              return (
                <section
                  key={m.id}
                  aria-labelledby={`module-${m.id}`}
                  className="rounded-lg border border-border bg-surface-1 p-3"
                >
                  <h2
                    id={`module-${m.id}`}
                    className="flex items-center justify-between gap-2 text-sm font-semibold"
                  >
                    <button
                      type="button"
                      aria-expanded={!isCollapsed}
                      onClick={() =>
                        setCollapsed((s) => {
                          const n = new Set(s);
                          if (n.has(m.id)) n.delete(m.id);
                          else n.add(m.id);
                          return n;
                        })
                      }
                      className="flex items-center gap-1 text-left"
                    >
                      {isCollapsed ? (
                        <ChevronRight className="size-4" aria-hidden="true" />
                      ) : (
                        <ChevronDown className="size-4" aria-hidden="true" />
                      )}
                      Module {mi + 1} · {m.title}
                    </button>
                    <span className="text-xs font-normal text-foreground-secondary">
                      {m.progress.completed}/{m.progress.total}
                      {m.progress.total > 0 && m.progress.completed === m.progress.total
                        ? " ✓"
                        : ""}
                    </span>
                  </h2>
                  {m.summary && !isCollapsed ? (
                    <p className="mt-1 text-xs text-foreground-secondary">{m.summary}</p>
                  ) : null}
                  {isCollapsed ? null : effective === "MAP" ? (
                    <ol className="mt-3 flex flex-wrap items-center gap-2">
                      {m.topics.map((t, ti) => (
                        <li key={t.id} className="flex items-center gap-2">
                          {ti > 0 ? (
                            <span aria-hidden="true" className="h-px w-3 bg-border-strong" />
                          ) : null}
                          <TopicNode
                            topic={t}
                            selected={selected === t.id}
                            dimmed={related !== null && !related.has(t.id)}
                            highlighted={related !== null && related.has(t.id) && t.id !== focus}
                            onSelect={() => setSelected(t.id)}
                            onFocusChange={(on) => setHovered(on ? t.id : null)}
                          />
                        </li>
                      ))}
                    </ol>
                  ) : (
                    <ul className="mt-2 divide-y divide-border">
                      {m.topics.map((t) => (
                        <li key={t.id}>
                          <button
                            type="button"
                            onClick={() => setSelected(t.id)}
                            aria-pressed={selected === t.id}
                            className={cn(
                              "flex w-full flex-wrap items-center gap-2 py-2 text-left text-sm",
                              selected === t.id && "font-medium",
                            )}
                          >
                            <StatusIcon status={t.status} />
                            <span className="min-w-0 flex-1">{t.title}</span>
                            <span className="text-xs text-foreground-secondary">
                              {STATUS_LABEL[t.status]} · {t.difficulty.toLowerCase()} · ~
                              {t.estMinutes} min
                              {t.optional ? " · optional" : ""}
                              {t.generalConcept ? " · general concept" : ""}
                              {t.recommended ? " · recommended" : ""}
                              {!t.prerequisitesMet ? " · recommended after its prerequisites" : ""}
                            </span>
                          </button>
                        </li>
                      ))}
                    </ul>
                  )}
                </section>
              );
            })}
        </div>
        <aside
          aria-label="Topic details"
          className="rounded-lg border border-border bg-surface-1 p-4 lg:sticky lg:top-4 lg:self-start"
        >
          {selected ? (
            <TopicDetails
              projectId={projectId}
              topicId={selected}
              readOnly={readOnly}
              byId={byId}
              onSelect={setSelected}
            />
          ) : (
            <p className="text-sm text-foreground-secondary">Select a topic to see its details.</p>
          )}
        </aside>
      </div>
    </div>
  );
}

function TopicNode({
  topic,
  selected,
  dimmed,
  highlighted,
  onSelect,
  onFocusChange,
}: {
  topic: TopicSummary;
  selected: boolean;
  dimmed: boolean;
  highlighted: boolean;
  onSelect: () => void;
  onFocusChange: (on: boolean) => void;
}) {
  return (
    <button
      type="button"
      aria-pressed={selected}
      onClick={onSelect}
      onMouseEnter={() => onFocusChange(true)}
      onMouseLeave={() => onFocusChange(false)}
      onFocus={() => onFocusChange(true)}
      onBlur={() => onFocusChange(false)}
      className={cn(
        "flex max-w-56 items-center gap-1.5 rounded-md border px-2 py-1.5 text-left text-xs transition-opacity",
        selected
          ? "border-primary ring-1 ring-primary"
          : highlighted
            ? "border-primary/70"
            : "border-border-strong",
        dimmed && "opacity-50",
      )}
    >
      <StatusIcon status={topic.status} />
      <span className="truncate">{topic.title}</span> <DifficultyBars level={topic.difficulty} />
      {topic.recommended ? (
        <Star className="size-3.5 shrink-0 text-primary" aria-label="Recommended" />
      ) : null}
      {!topic.prerequisitesMet ? (
        <LockOpen
          className="size-3.5 shrink-0 text-foreground-muted"
          aria-label="Recommended after its prerequisites"
        />
      ) : null}
      {topic.optional ? (
        <span className="rounded bg-surface-2 px-1 text-[10px] text-foreground-secondary">
          Optional
        </span>
      ) : null}
      <span className="sr-only">
        , {STATUS_LABEL[topic.status]}
        {topic.generalConcept ? ", general concept" : ""}
      </span>
    </button>
  );
}

function TopicDetails({
  projectId,
  topicId,
  readOnly,
  byId,
  onSelect,
}: {
  projectId: string;
  topicId: string;
  readOnly: boolean;
  byId: Map<string, TopicSummary>;
  onSelect: (id: string) => void;
}) {
  const topic = useTopic(topicId);
  const setStatus = useSetTopicStatus(projectId);
  const [undo, setUndo] = useState<{
    topicId: string;
    previous: TopicStatus;
    label: string;
  } | null>(null);
  if (topic.isPending) return <Skeleton className="h-48" />;
  if (topic.isError) return <ErrorState error={topic.error} onRetry={() => void topic.refetch()} />;
  const t = topic.data;
  const change = (status: TopicStatus, label: string) => {
    setUndo({ topicId: t.id, previous: t.status, label });
    setStatus.mutate({ topicId: t.id, status });
  };
  return (
    <div className="flex flex-col gap-3 text-sm">
      <h3 className="text-base font-semibold">{t.title}</h3>
      <p className="flex flex-wrap items-center gap-2 text-xs text-foreground-secondary">
        <DifficultyBars level={t.difficulty} /> {t.difficulty.toLowerCase()} · ~{t.estMinutes} min ·{" "}
        <StatusIcon status={t.status} /> {STATUS_LABEL[t.status]}
        {t.optional ? " · optional" : ""}
      </p>
      {t.description ? <p>{t.description}</p> : null}
      <div>
        <h4 className="text-xs font-semibold text-foreground-secondary uppercase">
          You will be able to
        </h4>
        <ul className="mt-1 list-disc pl-5">
          {t.objectives.map((o) => (
            <li key={o}>{o}</li>
          ))}
        </ul>
      </div>
      {t.prerequisites.length > 0 ? (
        <div>
          <h4 className="text-xs font-semibold text-foreground-secondary uppercase">Requires</h4>
          <ul className="mt-1 flex flex-col gap-1">
            {t.prerequisites.map((p) => (
              <li key={p.id}>
                <button
                  type="button"
                  onClick={() => onSelect(p.id)}
                  className="flex items-center gap-1.5 text-left hover:underline"
                >
                  <StatusIcon status={byId.get(p.id)?.status ?? p.status} /> {p.title}
                </button>
              </li>
            ))}
          </ul>
        </div>
      ) : null}
      <div>
        <h4 className="text-xs font-semibold text-foreground-secondary uppercase">In your code</h4>
        {t.generalConcept || t.anchors.length === 0 ? (
          <p className="mt-1 text-foreground-secondary">
            General concept: not tied to a specific place in this project.
          </p>
        ) : (
          <ul className="mt-1 flex flex-col gap-1">
            {t.anchors.map((a) => (
              <li key={`${a.path}:${a.startLine}`}>
                {a.valid ? (
                  <Link
                    href={codeHref(projectId, {
                      path: a.path,
                      startLine: a.startLine,
                      endLine: a.endLine,
                    })}
                    className="font-mono text-xs text-primary underline underline-offset-2"
                  >
                    {a.path.split("/").pop()}:{a.startLine}–{a.endLine}
                  </Link>
                ) : (
                  <span className="font-mono text-xs text-foreground-muted">
                    {a.path.split("/").pop()} (moved or removed since the path was generated)
                  </span>
                )}
                {a.symbol ? (
                  <span className="block text-xs text-foreground-secondary">
                    {a.symbol.split(/[#/]/).pop()}
                  </span>
                ) : null}
              </li>
            ))}
          </ul>
        )}
      </div>
      {t.lesson.exists || !readOnly ? (
        <Button
          asChild
          size="sm"
          variant={t.lesson.exists ? "default" : "secondary"}
          className="w-fit"
        >
          <Link href={`/projects/${projectId}/learn/topics/${t.id}`}>
            <BookOpen aria-hidden="true" /> {t.lesson.exists ? "Open lesson" : "Start lesson"}
          </Link>
        </Button>
      ) : null}
      {!readOnly ? (
        <Button asChild size="sm" variant="secondary" className="w-fit">
          <Link href={`/projects/${projectId}/practice#topic-${t.id}`}>
            <ClipboardCheck aria-hidden="true" /> Take quiz
          </Link>
        </Button>
      ) : null}
      {readOnly ? (
        <p className="text-xs text-foreground-secondary">This path is archived and read-only.</p>
      ) : (
        <div className="flex flex-wrap gap-2">
          {t.status !== "COMPLETED" ? (
            <Button
              size="sm"
              onClick={() => change("COMPLETED", "Marked complete")}
              disabled={setStatus.isPending}
            >
              Mark complete
            </Button>
          ) : null}
          {t.status !== "SKIPPED" ? (
            <Button
              size="sm"
              variant="outline"
              onClick={() => change("SKIPPED", "Skipped")}
              disabled={setStatus.isPending}
            >
              Skip
            </Button>
          ) : null}
          {t.status !== "NOT_STARTED" ? (
            <Button
              size="sm"
              variant="ghost"
              onClick={() => change("NOT_STARTED", "Reset")}
              disabled={setStatus.isPending}
            >
              Reset
            </Button>
          ) : null}
        </div>
      )}
      {undo && undo.topicId === t.id && !setStatus.isPending ? (
        <p role="status" className="flex items-center gap-2 text-xs">
          {undo.label}.
          <button
            type="button"
            className="text-primary underline underline-offset-2"
            onClick={() => {
              setStatus.mutate({ topicId: undo.topicId, status: undo.previous });
              setUndo(null);
            }}
          >
            Undo
          </button>
        </p>
      ) : null}
      {setStatus.isError ? (
        <p className="text-xs text-danger" role="alert">
          {(setStatus.error as Error).message}
        </p>
      ) : null}
    </div>
  );
}

const LESSON_STATUS: Record<string, string> = {
  READY: "Ready",
  GENERATING: "Generating…",
  FAILED: "Last attempt failed",
  NONE: "Not generated yet",
};

/** Lessons of this path in path order with their state (P7-09). */
function LessonsList({ projectId, readOnly }: { projectId: string; readOnly: boolean }) {
  const lessons = useLessons(projectId);
  if (lessons.isPending) return <Skeleton className="h-40" />;
  if (lessons.isError)
    return <ErrorState error={lessons.error} onRetry={() => void lessons.refetch()} />;
  if (readOnly)
    return (
      <p className="text-sm text-foreground-secondary">Lessons are listed for the active path.</p>
    );
  return (
    <section aria-label="Lessons" className="rounded-lg border border-border bg-surface-1 p-3">
      <ul className="divide-y divide-border">
        {lessons.data.map((l) => (
          <li
            key={l.topicId}
            className="flex flex-wrap items-center justify-between gap-2 py-2 text-sm"
          >
            <span className="min-w-0">
              <Link
                href={`/projects/${projectId}/learn/topics/${l.topicId}`}
                className="font-medium hover:underline"
              >
                {l.topicTitle}
              </Link>
              <span className="block text-xs text-foreground-secondary">{l.moduleTitle}</span>
            </span>
            <span className="text-xs text-foreground-secondary">
              {LESSON_STATUS[l.lessonStatus] ?? l.lessonStatus}
              {l.version ? ` · version ${l.version}` : ""} ·{" "}
              {STATUS_LABEL[l.topicStatus as TopicStatus] ?? l.topicStatus}
            </span>
          </li>
        ))}
      </ul>
    </section>
  );
}
