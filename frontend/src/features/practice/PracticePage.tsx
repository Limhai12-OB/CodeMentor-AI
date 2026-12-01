"use client";

import { ClipboardCheck, Route } from "lucide-react";
import Link from "next/link";
import { EmptyState } from "@/components/common/EmptyState";
import { ErrorState } from "@/components/common/ErrorState";
import { PageHeader } from "@/components/common/PageHeader";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Skeleton } from "@/components/ui/skeleton";
import { useActivePath, type TopicSummary } from "@/features/learning/api";
import { BAND_LABEL, useMastery } from "@/features/progress/api";
import { ProjectNav } from "@/features/projects/ProjectNav";
import {
  objectiveLabel,
  percent,
  TYPE_LABEL,
  useAttemptHistory,
  useTopicQuizzes,
  type AttemptSummary,
} from "./api";
import { QuizGenerator, runnerHref } from "./QuizGenerator";

export function resultsHref(projectId: string, attemptId: string): string {
  return `/projects/${projectId}/practice/attempts/${attemptId}`;
}

/**
 * S7 Practice home (FR-091, FR-098): one quiz card per topic of the active path, grouped by
 * module, and recent attempts. Scores are shown as plain results, never as mastery claims.
 */
export function PracticePage({ projectId }: { projectId: string }) {
  const path = useActivePath(projectId);
  const history = useAttemptHistory(projectId);
  const next = path.data?.modules
    .flatMap((m) => m.topics)
    .find((t) => t.status !== "COMPLETED" && t.status !== "SKIPPED");

  return (
    <div className="flex flex-col gap-6">
      <PageHeader
        title="Practice Lab"
        description="Check your understanding with questions about this project's own code."
      />
      <ProjectNav projectId={projectId} />
      {path.isPending ? (
        <Skeleton className="h-64" />
      ) : path.isError ? (
        <ErrorState error={path.error} onRetry={() => void path.refetch()} />
      ) : !path.data ? (
        <EmptyState
          icon={Route}
          title="No learning path yet"
          description="Answer three quick questions and CodeMentor builds a path from this project. Quizzes follow its topics."
          action={
            <Button asChild>
              <Link href={`/projects/${projectId}/learn`}>Start onboarding</Link>
            </Button>
          }
        />
      ) : (
        <div className="grid gap-6 lg:grid-cols-[minmax(0,1fr)_20rem]">
          <section aria-labelledby="topic-quizzes" className="flex flex-col gap-4">
            <h2
              id="topic-quizzes"
              className="text-xs font-semibold tracking-wide text-foreground-secondary uppercase"
            >
              Topic quizzes
            </h2>
            {path.data.modules.map((m) => (
              <div key={m.id} className="flex flex-col gap-2">
                <h3 className="text-sm font-semibold">
                  Module {m.position + 1} · {m.title}
                </h3>
                <ul className="flex flex-col divide-y divide-border rounded-lg border border-border">
                  {m.topics.map((t) => (
                    <TopicQuizRow key={t.id} projectId={projectId} topic={t} />
                  ))}
                </ul>
              </div>
            ))}
          </section>
          <div className="flex flex-col gap-6">
            <WeakAreas projectId={projectId} />
            <section aria-labelledby="recent-attempts" className="flex flex-col gap-2">
              <h2
                id="recent-attempts"
                className="text-xs font-semibold tracking-wide text-foreground-secondary uppercase"
              >
                Recent attempts
              </h2>
              {history.isPending ? (
                <Skeleton className="h-32" />
              ) : history.isError ? (
                <ErrorState error={history.error} onRetry={() => void history.refetch()} />
              ) : history.data.items.length === 0 ? (
                <EmptyState
                  icon={ClipboardCheck}
                  title="No practice yet"
                  description="Quizzes are written from the code each topic is about."
                  action={
                    next ? (
                      <Button asChild size="sm">
                        <a href={`#topic-${next.id}`}>Start a quiz for the next topic</a>
                      </Button>
                    ) : undefined
                  }
                />
              ) : (
                <ul className="flex flex-col divide-y divide-border rounded-lg border border-border">
                  {history.data.items.map((a) => (
                    <RecentAttempt key={a.id} projectId={projectId} attempt={a} />
                  ))}
                </ul>
              )}
            </section>
          </div>
        </div>
      )}
    </div>
  );
}

function RecentAttempt({ projectId, attempt }: { projectId: string; attempt: AttemptSummary }) {
  return (
    <li className="flex flex-col gap-1 p-3 text-sm">
      <span className="font-medium">{attempt.topicTitle ?? "Weak areas"}</span>
      <span className="text-foreground-secondary">
        {attempt.objective.total > 0 ? objectiveLabel(attempt.objective) : "Written answers"}
        {attempt.submittedAt ? ` · ${new Date(attempt.submittedAt).toLocaleString()}` : ""}
        {attempt.pending > 0
          ? ` · ${attempt.pending} pending evaluation${attempt.pending > 1 ? "s" : ""}`
          : ""}
      </span>
      <Link
        href={resultsHref(projectId, attempt.id)}
        className="w-fit text-primary underline-offset-2 hover:underline"
      >
        View results
      </Link>
    </li>
  );
}

function TopicQuizRow({ projectId, topic }: { projectId: string; topic: TopicSummary }) {
  const quizzes = useTopicQuizzes(topic.id);
  const ready = quizzes.data?.find((q) => q.status === "READY");
  const generating = quizzes.data?.find((q) => q.status === "GENERATING" && q.job);
  const best = quizzes.data
    ?.map((q) => q.bestScore)
    .filter((s): s is number => s != null)
    .reduce<number | null>((a, b) => (a == null || b > a ? b : a), null);
  const attempts = quizzes.data?.reduce((n, q) => n + q.attempts, 0) ?? 0;

  return (
    <li id={`topic-${topic.id}`} className="flex scroll-mt-20 flex-wrap items-center gap-3 p-3">
      <div className="flex min-w-48 flex-1 flex-col gap-1">
        <span className="font-medium">{topic.title}</span>
        <span className="flex flex-wrap items-center gap-1 text-xs text-foreground-secondary">
          <Badge variant="outline">{topic.difficulty.toLowerCase()}</Badge>
          {ready ? (
            <>
              <span>{ready.questionCount} questions:</span>
              {ready.types.map((t) => (
                <Badge key={t} variant="secondary">
                  {TYPE_LABEL[t] ?? t}
                </Badge>
              ))}
            </>
          ) : null}
        </span>
        <span className="text-xs text-foreground-secondary">
          {quizzes.isPending
            ? "Loading…"
            : attempts === 0
              ? "Not attempted"
              : `Best: ${percent(best) ?? "pending"} · ${attempts} attempt${attempts > 1 ? "s" : ""}`}
        </span>
      </div>
      <div className="flex flex-wrap items-start justify-end gap-2">
        {ready && !generating ? (
          <Button asChild size="sm" variant={attempts > 0 ? "secondary" : "default"}>
            <Link href={runnerHref(projectId, ready.id)}>
              {attempts > 0 ? "Retake" : "Start quiz"}
            </Link>
          </Button>
        ) : null}
        <QuizGenerator
          projectId={projectId}
          topicId={topic.id}
          label={ready ? "New questions" : "Start quiz"}
          variant={ready ? "secondary" : "default"}
          resumeJobId={generating?.job?.id ?? null}
        />
      </div>
    </li>
  );
}

/**
 * S7 › Practice weak areas (FR-099): one quiz across topics on the concepts whose estimate is
 * "needs review" or "developing". Hidden until there is such a concept.
 */
function WeakAreas({ projectId }: { projectId: string }) {
  const mastery = useMastery(projectId);
  const weak = (mastery.data?.concepts ?? []).filter(
    (c) => c.band === "NEEDS_REVIEW" || c.band === "DEVELOPING",
  );
  if (weak.length === 0) return null;
  return (
    <section aria-labelledby="weak-areas" className="flex flex-col gap-2">
      <h2
        id="weak-areas"
        className="text-xs font-semibold tracking-wide text-foreground-secondary uppercase"
      >
        Weak areas
      </h2>
      <ul className="text-sm">
        {weak.map((c) => (
          <li key={c.key} className="flex justify-between gap-2">
            <span>{c.label}</span>
            <span className="text-foreground-secondary">{BAND_LABEL[c.band]}</span>
          </li>
        ))}
      </ul>
      <QuizGenerator
        projectId={projectId}
        topicId={null}
        label={`Practice weak areas (${weak.length} ${weak.length === 1 ? "concept" : "concepts"})`}
      />
    </section>
  );
}
