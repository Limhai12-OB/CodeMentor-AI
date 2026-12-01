"use client";

import {
  ClipboardCheck,
  Gauge,
  Info,
  MoreHorizontal,
  Route,
  RotateCcw,
  Sparkles,
} from "lucide-react";
import Link from "next/link";
import { useState } from "react";
import { ConfirmDialog } from "@/components/common/ConfirmDialog";
import { EmptyState } from "@/components/common/EmptyState";
import { PageHeader } from "@/components/common/PageHeader";
import { QueryState } from "@/components/common/QueryState";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuTrigger,
} from "@/components/ui/dropdown-menu";
import { NativeSelect } from "@/components/ui/native-select";
import { Popover, PopoverContent, PopoverTrigger } from "@/components/ui/popover";
import { Skeleton } from "@/components/ui/skeleton";
import { useAttemptHistory } from "@/features/practice/api";
import { ProjectNav } from "@/features/projects/ProjectNav";
import { useProject } from "@/features/projects/api";
import {
  BAND_LABEL,
  HISTORY_TYPES,
  formatWhen,
  topicHref,
  useHistory,
  useMastery,
  useProgressSummary,
  useRecommendations,
  useResetProgress,
  type ConceptMastery,
  type HistoryEntry,
  type MasteryView,
  type ProgressSummary,
} from "./api";

const BAND_ORDER = ["STRONG", "DEVELOPING", "NEEDS_REVIEW", "NOT_ENOUGH_DATA"] as const;

/**
 * S8 Learning Progress: where you stand, honestly, and what to do next. Topic completion is
 * countable; knowledge is shown as bands with their evidence, never as a grade. No streaks,
 * points or badges.
 */
export function ProgressPage({ projectId }: { projectId: string }) {
  const project = useProject(projectId);
  const summary = useProgressSummary(projectId);
  const [resetOpen, setResetOpen] = useState(false);
  const reset = useResetProgress(projectId);
  const name = project.data?.name ?? "";

  return (
    <div className="mx-auto w-full max-w-[1200px] space-y-6 px-4 py-6 sm:px-6">
      <ProjectNav projectId={projectId} />
      <PageHeader
        title={name ? `Progress · ${name}` : "Progress"}
        description="Where you stand in this project, and what to do next."
        actions={
          <DropdownMenu>
            <DropdownMenuTrigger asChild>
              <Button variant="outline" size="icon" aria-label="More progress actions">
                <MoreHorizontal aria-hidden="true" />
              </Button>
            </DropdownMenuTrigger>
            <DropdownMenuContent align="end">
              <DropdownMenuItem
                className="text-danger"
                disabled={!name}
                onSelect={() => setResetOpen(true)}
              >
                <RotateCcw aria-hidden="true" />
                Reset progress…
              </DropdownMenuItem>
            </DropdownMenuContent>
          </DropdownMenu>
        }
      />
      {reset.isSuccess && (
        <p role="status" className="text-sm text-foreground-secondary">
          Progress was reset. Your learning path, lessons and quizzes are still here.
        </p>
      )}

      <QueryState query={summary} loading={<Rows n={4} />} errorTitle="Couldn't load progress">
        {(s) =>
          s.pathId === null ? (
            <EmptyState
              icon={Route}
              title="No learning path yet"
              description="Answer three quick questions and CodeMentor builds a path from this project."
              action={
                <Button asChild>
                  <Link href={`/projects/${projectId}/learn`}>Start onboarding</Link>
                </Button>
              }
            />
          ) : (
            <div className="grid gap-4 lg:grid-cols-2">
              <div className="space-y-4">
                <TopicProgressCard summary={s} />
                <KnowledgeCard projectId={projectId} />
              </div>
              <div className="space-y-4">
                <RecommendedCard projectId={projectId} />
                <AssessmentHistoryCard projectId={projectId} />
                <LearningHistoryCard projectId={projectId} />
              </div>
            </div>
          )
        }
      </QueryState>

      <ConfirmDialog
        open={resetOpen}
        onOpenChange={setResetOpen}
        title="Reset progress?"
        description={
          <>
            This removes your topic progress, quiz attempts, knowledge estimates and learning
            history for <strong>{name}</strong>. Your learning path, lessons and quizzes stay. Type
            the project name to confirm.
          </>
        }
        confirmLabel="Reset progress"
        typedConfirmation={name}
        destructive
        onConfirm={() => reset.mutate(name, { onSuccess: () => setResetOpen(false) })}
      />
      {reset.isError && (
        <p role="alert" className="text-sm text-danger">
          The reset didn&apos;t go through. Nothing was deleted; try again.
        </p>
      )}
    </div>
  );
}

function TopicProgressCard({ summary: s }: { summary: ProgressSummary }) {
  const label = `${s.overall.completed} of ${s.overall.total} topics completed`;
  return (
    <Card>
      <CardHeader>
        <CardTitle role="heading" aria-level={2}>
          Topic progress
        </CardTitle>
        <CardDescription>{label}</CardDescription>
      </CardHeader>
      <CardContent className="space-y-3 text-sm">
        <Bar label={label} value={s.overall.completed} max={s.overall.total} />
        <ul className="space-y-1">
          {s.modules.map((m) => (
            <li key={m.moduleId} className="flex justify-between gap-2">
              <span>{m.title}</span>
              <span className="text-foreground-secondary">
                {m.completed}/{m.total}
                {m.total > 0 && m.completed === m.total ? " ✓" : ""}
              </span>
            </li>
          ))}
        </ul>
        <p className="text-foreground-secondary">
          {s.quizzesTaken === 1 ? "1 quiz taken" : `${s.quizzesTaken} quizzes taken`}
          {s.timeThisWeekSeconds > 0
            ? ` · about ${Math.max(1, Math.round(s.timeThisWeekSeconds / 60))} min of study in the last 7 days`
            : ""}
        </p>
      </CardContent>
    </Card>
  );
}

/** Knowledge estimate grouped by band (UX §6: a band, not a grade). */
function KnowledgeCard({ projectId }: { projectId: string }) {
  const mastery = useMastery(projectId);
  return (
    <Card>
      <CardHeader className="flex flex-row items-start justify-between space-y-0">
        <div className="space-y-1.5">
          <CardTitle role="heading" aria-level={2}>
            Knowledge estimate
          </CardTitle>
          <CardDescription>From your quiz answers, per concept.</CardDescription>
        </div>
        {mastery.data && (
          <Popover>
            <PopoverTrigger asChild>
              <Button variant="ghost" size="icon" aria-label="How knowledge is estimated">
                <Info aria-hidden="true" />
              </Button>
            </PopoverTrigger>
            <PopoverContent className="w-80 text-sm">
              {mastery.data.disclaimer} Treat this as a guide, not a grade.
            </PopoverContent>
          </Popover>
        )}
      </CardHeader>
      <CardContent>
        <QueryState query={mastery} loading={<Rows n={4} />} errorTitle="Couldn't load estimates">
          {(m) => <Bands projectId={projectId} view={m} />}
        </QueryState>
      </CardContent>
    </Card>
  );
}

function Bands({ projectId, view }: { projectId: string; view: MasteryView }) {
  if (view.concepts.every((c) => c.evidenceCount === 0 && c.disputedExcluded === 0)) {
    return (
      <EmptyState
        icon={Gauge}
        title="Answer a few quiz questions to see estimates"
        description="Estimates need at least two graded answers on a concept."
        action={
          <Button asChild variant="outline">
            <Link href={`/projects/${projectId}/practice`}>Go to Practice Lab</Link>
          </Button>
        }
      />
    );
  }
  return (
    <div className="space-y-4 text-sm">
      {BAND_ORDER.map((band) => {
        const rows = view.concepts.filter((c) => c.band === band);
        if (rows.length === 0) return null;
        return (
          <section key={band} aria-labelledby={`band-${band}`}>
            <h3 id={`band-${band}`} className="font-medium text-foreground">
              {BAND_LABEL[band]}
            </h3>
            <ul className="mt-1 space-y-1">
              {rows.map((c) => (
                <ConceptRow key={c.key} projectId={projectId} concept={c} />
              ))}
            </ul>
          </section>
        );
      })}
    </div>
  );
}

function ConceptRow({ projectId, concept: c }: { projectId: string; concept: ConceptMastery }) {
  const answers =
    c.evidenceCount === 0
      ? "no graded answers yet"
      : `based on ${c.evidenceCount} ${c.evidenceCount === 1 ? "answer" : "answers"}` +
        (c.aiEvaluatedCount > 0 ? ` (${c.aiEvaluatedCount} AI-evaluated)` : "");
  return (
    <li className="flex flex-wrap items-center justify-between gap-2 pl-3">
      <span>
        {c.label} <span className="text-foreground-secondary">· {answers}</span>
      </span>
      <Popover>
        <PopoverTrigger asChild>
          <Button
            variant="link"
            size="sm"
            className="h-auto p-0"
            aria-label={`Details: ${c.label}`}
          >
            Details
          </Button>
        </PopoverTrigger>
        <PopoverContent className="w-80 space-y-2 text-sm">
          <p className="font-medium">{c.label}</p>
          <p>
            {BAND_LABEL[c.band]} · {answers}
          </p>
          {c.estimate !== null && <p>Estimate (approximate): {c.estimate.toFixed(1)} of 1</p>}
          {c.lastEvidenceAt && <p>Latest answer: {formatWhen(c.lastEvidenceAt)}</p>}
          {c.disputedExcluded > 0 && (
            <p>
              {c.disputedExcluded} disputed {c.disputedExcluded === 1 ? "answer is" : "answers are"}{" "}
              excluded.
            </p>
          )}
          {c.topicIds.length > 0 && (
            <p>
              <Link
                href={topicHref(projectId, c.topicIds[0])}
                className="text-primary hover:underline"
              >
                Open the topic
              </Link>
            </p>
          )}
        </PopoverContent>
      </Popover>
    </li>
  );
}

function RecommendedCard({ projectId }: { projectId: string }) {
  const recs = useRecommendations(projectId);
  return (
    <Card>
      <CardHeader>
        <CardTitle role="heading" aria-level={2}>
          Recommended
        </CardTitle>
      </CardHeader>
      <CardContent>
        <QueryState
          query={recs}
          loading={<Rows n={3} />}
          errorTitle="Couldn't load recommendations"
        >
          {(items) =>
            items.length === 0 ? (
              <p className="text-sm text-foreground-secondary">
                Nothing to recommend right now: every topic in your path is done.
              </p>
            ) : (
              <ul className="space-y-3 text-sm">
                {items.map((r) => (
                  <li key={r.topicId} className="flex items-start justify-between gap-3">
                    <div className="space-y-1">
                      <p>{r.reasonText}</p>
                      {r.coachNote && (
                        <p className="text-foreground-secondary">
                          <span className="inline-flex items-center gap-1 text-xs font-medium text-ai">
                            <Sparkles className="size-3.5" aria-hidden="true" />
                            Coach note · AI-generated:
                          </span>{" "}
                          {r.coachNote}
                        </p>
                      )}
                    </div>
                    <Button asChild size="sm" variant="outline">
                      <Link href={topicHref(projectId, r.topicId)} aria-label={`Go: ${r.title}`}>
                        Go
                      </Link>
                    </Button>
                  </li>
                ))}
              </ul>
            )
          }
        </QueryState>
      </CardContent>
    </Card>
  );
}

function AssessmentHistoryCard({ projectId }: { projectId: string }) {
  const attempts = useAttemptHistory(projectId, 5);
  return (
    <Card>
      <CardHeader className="flex flex-row items-center justify-between space-y-0">
        <CardTitle role="heading" aria-level={2}>
          Assessment history
        </CardTitle>
        <Link
          href={`/projects/${projectId}/practice`}
          className="text-sm text-primary hover:underline"
        >
          View all
        </Link>
      </CardHeader>
      <CardContent>
        <QueryState query={attempts} loading={<Rows n={3} />} errorTitle="Couldn't load attempts">
          {(page) =>
            page.items.length === 0 ? (
              <EmptyState
                icon={ClipboardCheck}
                title="No practice yet"
                description="Quizzes about your project's code show up here."
                action={
                  <Button asChild variant="outline">
                    <Link href={`/projects/${projectId}/practice`}>
                      Start a quiz for the next topic
                    </Link>
                  </Button>
                }
              />
            ) : (
              <ul className="divide-y divide-border text-sm">
                {page.items.map((a) => (
                  <li key={a.id} className="flex flex-wrap gap-x-3 py-2 first:pt-0 last:pb-0">
                    {a.submittedAt && (
                      <time
                        dateTime={a.submittedAt}
                        className="w-14 shrink-0 text-foreground-secondary"
                      >
                        {formatWhen(a.submittedAt)}
                      </time>
                    )}
                    <Link
                      href={`/projects/${projectId}/practice/attempts/${a.id}`}
                      className="min-w-0 flex-1 hover:underline"
                    >
                      {a.topicTitle ?? "Weak areas"}
                    </Link>
                    <span className="text-foreground-secondary">
                      {a.objective.correct}/{a.objective.total}
                      {a.aiEvaluated > 0 ? ` · ${a.aiEvaluated} AI-evaluated` : ""}
                      {a.pending > 0 ? ` · ${a.pending} pending` : ""}
                    </span>
                  </li>
                ))}
              </ul>
            )
          }
        </QueryState>
      </CardContent>
    </Card>
  );
}

function LearningHistoryCard({ projectId }: { projectId: string }) {
  const [type, setType] = useState("");
  const history = useHistory(projectId, type);
  const entries = history.data?.pages.flatMap((p) => p.items) ?? [];
  return (
    <Card>
      <CardHeader className="flex flex-row flex-wrap items-center justify-between gap-2 space-y-0">
        <CardTitle role="heading" aria-level={2}>
          Learning history
        </CardTitle>
        <label className="flex items-center gap-2 text-sm">
          <span className="text-foreground-secondary">Show</span>
          <NativeSelect value={type} onChange={(e) => setType(e.target.value)}>
            {HISTORY_TYPES.map((t) => (
              <option key={t.value} value={t.value}>
                {t.label}
              </option>
            ))}
          </NativeSelect>
        </label>
      </CardHeader>
      <CardContent className="space-y-3 text-sm">
        {history.isPending ? (
          <Rows n={4} />
        ) : history.isError ? (
          <p role="alert">Couldn&apos;t load the history.</p>
        ) : entries.length === 0 ? (
          <p className="text-foreground-secondary">No activity of this kind yet.</p>
        ) : (
          <HistoryByDay projectId={projectId} entries={entries} />
        )}
        {history.hasNextPage && (
          <Button
            variant="outline"
            size="sm"
            onClick={() => void history.fetchNextPage()}
            disabled={history.isFetchingNextPage}
          >
            {history.isFetchingNextPage ? "Loading…" : "Load more"}
          </Button>
        )}
      </CardContent>
    </Card>
  );
}

function HistoryByDay({ projectId, entries }: { projectId: string; entries: HistoryEntry[] }) {
  const days = new Map<string, HistoryEntry[]>();
  for (const e of entries) {
    const day = new Date(e.createdAt).toLocaleDateString(undefined, {
      weekday: "short",
      month: "short",
      day: "numeric",
    });
    days.set(day, [...(days.get(day) ?? []), e]);
  }
  return (
    <div className="space-y-3">
      {[...days.entries()].map(([day, items]) => (
        <section key={day} aria-label={day}>
          <h3 className="text-xs font-medium tracking-wide text-foreground-secondary uppercase">
            {day}
          </h3>
          <ul className="mt-1 space-y-1">
            {items.map((e) => (
              <li key={e.id} className="flex gap-3">
                <time dateTime={e.createdAt} className="w-12 shrink-0 text-foreground-secondary">
                  {new Date(e.createdAt).toLocaleTimeString(undefined, {
                    hour: "2-digit",
                    minute: "2-digit",
                  })}
                </time>
                {e.topicId ? (
                  <Link href={topicHref(projectId, e.topicId)} className="hover:underline">
                    {e.title}
                  </Link>
                ) : (
                  <span>{e.title}</span>
                )}
              </li>
            ))}
          </ul>
        </section>
      ))}
    </div>
  );
}

function Bar({ label, value, max }: { label: string; value: number; max: number }) {
  return (
    <div
      role="progressbar"
      aria-label={label}
      aria-valuemin={0}
      aria-valuemax={max}
      aria-valuenow={value}
      className="h-2 overflow-hidden rounded-full bg-muted"
    >
      <div
        className="h-full rounded-full bg-primary"
        style={{ width: `${max === 0 ? 0 : (100 * value) / max}%` }}
      />
    </div>
  );
}

function Rows({ n }: { n: number }) {
  return (
    <div className="space-y-3" role="status" aria-busy="true" aria-label="Loading">
      {Array.from({ length: n }, (_, i) => (
        <Skeleton key={i} className="h-5 w-full" />
      ))}
    </div>
  );
}
