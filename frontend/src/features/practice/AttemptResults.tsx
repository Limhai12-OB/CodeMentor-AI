"use client";

import { CheckCircle2, CircleDashed, Flag, Hourglass, Sparkles, XCircle } from "lucide-react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { useEffect, useState } from "react";
import { ErrorState } from "@/components/common/ErrorState";
import { AiMarkdown } from "@/components/markdown/AiMarkdown";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Skeleton } from "@/components/ui/skeleton";
import { cn } from "@/lib/utils";
import { useAiAvailability } from "@/features/ai/useAiAvailability";
import { codeHref } from "@/features/code/target";
import { isTerminal, useJob } from "@/features/jobs/useJob";
import {
  objectiveLabel,
  percent,
  TYPE_LABEL,
  useAttempt,
  useDispute,
  useEvaluate,
  useQuiz,
  useStartAttempt,
  type AnswerInput,
  type AnswerResult,
  type AttemptResult,
  type QuestionView,
} from "./api";
import { Excerpt } from "./QuizRunner";
import { QuizGenerator, runnerHref } from "./QuizGenerator";

const CONFIDENCE: Record<string, string> = { HIGH: "high", MEDIUM: "medium", LOW: "low" };

/**
 * S7b Attempt results (FR-096, FR-097, FR-100): objective score and AI-evaluated answers
 * separately, per-question feedback with the expected answer and sources, disputes, pending
 * evaluations with "Evaluate now", and retry / new questions.
 */
export function AttemptResults({ projectId, attemptId }: { projectId: string; attemptId: string }) {
  const attempt = useAttempt(attemptId);
  const quiz = useQuiz(attempt.data?.quizId ?? "");
  const [evaluationJob, setEvaluationJob] = useState<string | null>(null);
  const gradingJobId =
    evaluationJob ??
    (attempt.data?.gradingJob && !isTerminal(attempt.data.gradingJob)
      ? attempt.data.gradingJob.id
      : null);
  const job = useJob(gradingJobId);
  const done = isTerminal(job.data);
  const { refetch } = attempt;

  useEffect(() => {
    if (gradingJobId && done) void refetch();
  }, [gradingJobId, done, refetch]);

  if (attempt.isPending) return <Skeleton className="h-96" />;
  if (attempt.isError)
    return <ErrorState error={attempt.error} onRetry={() => void attempt.refetch()} />;
  const a = attempt.data;
  if (!a.submittedAt)
    return (
      <div className="flex flex-col gap-3 text-sm">
        <p>This attempt hasn&apos;t been submitted yet.</p>
        <Button asChild className="w-fit">
          <Link href={runnerHref(projectId, a.quizId)}>Continue the quiz</Link>
        </Button>
      </div>
    );
  const questions = new Map((quiz.data?.questions ?? []).map((q) => [q.id, q]));
  const grading = gradingJobId != null && !done;

  return (
    <div className="flex flex-col gap-6">
      <Summary attempt={a} grading={grading} />
      {a.status === "PARTIALLY_PENDING" && !grading ? (
        <PendingBanner
          attemptId={attemptId}
          count={a.results.filter((r) => r.status === "PENDING").length}
          onStarted={setEvaluationJob}
        />
      ) : null}
      <ol className="flex flex-col gap-4">
        {a.results.map((r, i) => (
          <li key={r.questionId}>
            <FeedbackPanel
              projectId={projectId}
              attemptId={attemptId}
              index={i}
              result={r}
              question={questions.get(r.questionId)}
              grading={grading}
            />
          </li>
        ))}
      </ol>
      <Actions projectId={projectId} quizId={a.quizId} topicId={quiz.data?.topicId ?? null} />
    </div>
  );
}

function Summary({ attempt: a, grading }: { attempt: AttemptResult; grading: boolean }) {
  const ai = a.results.filter((r) => r.grader && r.grader !== "DETERMINISTIC");
  const models = [...new Set(ai.map((r) => r.grader as string))];
  const pending = a.results.filter((r) => r.status === "PENDING").length;
  return (
    <header className="flex flex-col gap-2">
      <h1 className="text-lg font-semibold" tabIndex={-1}>
        Results
      </h1>
      <div className="flex flex-wrap items-baseline gap-x-6 gap-y-1">
        {a.objective.total > 0 ? (
          <p className="text-2xl font-semibold">{objectiveLabel(a.objective)}</p>
        ) : null}
        {a.score != null ? (
          <p className="text-sm text-foreground-secondary">Overall {percent(a.score)}</p>
        ) : null}
      </div>
      {grading ? (
        <p className="text-sm" aria-live="polite">
          Evaluating your written answers…
        </p>
      ) : null}
      {ai.length > 0 ? (
        <p className="text-sm text-foreground-secondary">
          {ai.length} answer{ai.length > 1 ? "s" : ""} evaluated by {models.join(", ")}
        </p>
      ) : null}
      {pending > 0 && !grading ? (
        <p className="text-sm text-foreground-secondary">
          {pending} answer{pending > 1 ? "s" : ""} waiting for AI evaluation
        </p>
      ) : null}
      {a.topicCompleted ? (
        <p className="flex items-center gap-1.5 text-sm text-success">
          <CheckCircle2 className="size-4" aria-hidden="true" /> Topic completed (70% or more)
        </p>
      ) : null}
    </header>
  );
}

function PendingBanner({
  attemptId,
  count,
  onStarted,
}: {
  attemptId: string;
  count: number;
  onStarted: (jobId: string) => void;
}) {
  const ai = useAiAvailability();
  const evaluate = useEvaluate(attemptId);
  const reason = ai.reason("ANSWER_EVALUATION");
  return (
    <div
      role="status"
      className="flex flex-wrap items-center justify-between gap-3 rounded-lg border border-border bg-surface-2 p-3 text-sm"
    >
      <span className="flex items-center gap-2">
        <Hourglass className="size-4" aria-hidden="true" />
        Waiting for AI evaluation ({count} answer{count > 1 ? "s" : ""})
        {reason && ai.state !== "checking" ? ` · ${reason}` : ""}
      </span>
      <Button
        size="sm"
        disabled={reason !== null || evaluate.isPending}
        onClick={() => evaluate.mutate("PENDING", { onSuccess: (r) => onStarted(r.job.id) })}
      >
        Evaluate now
      </Button>
      {evaluate.isError ? <ErrorState error={evaluate.error} className="w-full" /> : null}
    </div>
  );
}

function answerText(r: AnswerResult, q: QuestionView | undefined): string | null {
  const y: AnswerInput | null = r.yourAnswer;
  if (!y) return null;
  if (y.text !== undefined && y.text !== null) return y.text;
  if (y.booleanAnswer !== undefined && y.booleanAnswer !== null)
    return y.booleanAnswer ? "True" : "False";
  if (y.selectedIndex !== undefined && y.selectedIndex !== null)
    return q?.options?.[y.selectedIndex] ?? `Option ${y.selectedIndex + 1}`;
  return null;
}

function expectedText(r: AnswerResult, q: QuestionView | undefined): string | null {
  const e = r.expected;
  if (e.correctIndex != null) return q?.options?.[e.correctIndex] ?? `Option ${e.correctIndex + 1}`;
  if (e.correctBoolean != null) return e.correctBoolean ? "True" : "False";
  return null;
}

function FeedbackPanel({
  projectId,
  attemptId,
  index,
  result: r,
  question: q,
  grading,
}: {
  projectId: string;
  attemptId: string;
  index: number;
  result: AnswerResult;
  question: QuestionView | undefined;
  grading: boolean;
}) {
  const [disputing, setDisputing] = useState(false);
  const [reason, setReason] = useState("");
  const dispute = useDispute(attemptId);
  const yours = answerText(r, q);
  const expected = expectedText(r, q);
  const ai = r.grader != null && r.grader !== "DETERMINISTIC";
  const paths = new Map(r.evidence.map((e) => [e.fileId, e.path]));
  const Icon =
    r.status !== "GRADED"
      ? CircleDashed
      : r.score === 1
        ? CheckCircle2
        : r.score === 0.5
          ? CircleDashed
          : XCircle;
  const verdict =
    r.status === "PENDING"
      ? grading
        ? "Evaluating…"
        : "Waiting for AI evaluation"
      : r.score === 1
        ? "Correct"
        : r.score === 0.5
          ? "Partly correct"
          : "Not correct";

  return (
    <article
      aria-labelledby={`result-${r.questionId}`}
      className="flex flex-col gap-3 rounded-lg border border-border p-4"
    >
      <header className="flex flex-wrap items-start justify-between gap-2">
        <h2 id={`result-${r.questionId}`} className="flex items-start gap-2 font-medium">
          <Icon
            className={cn(
              "mt-0.5 size-4 shrink-0",
              r.status === "GRADED" && r.score === 1 && "text-success",
              r.status === "GRADED" && r.score === 0 && "text-danger",
            )}
            aria-hidden="true"
          />
          <span>
            {index + 1}. {q?.prompt ?? "Question"}
          </span>
        </h2>
        <div className="flex flex-wrap items-center gap-1.5 text-xs">
          {q ? <Badge variant="secondary">{TYPE_LABEL[q.type] ?? q.type}</Badge> : null}
          <Badge variant="outline">{verdict}</Badge>
          {r.hintUsed ? <Badge variant="outline">Hint used</Badge> : null}
          {r.disputed ? <Badge variant="destructive">Disputed</Badge> : null}
        </div>
      </header>

      {q?.excerpt ? <Excerpt projectId={projectId} excerpt={q.excerpt} /> : null}

      <dl className="grid gap-2 text-sm sm:grid-cols-[10rem_minmax(0,1fr)]">
        <dt className="text-foreground-secondary">Your answer</dt>
        <dd className="whitespace-pre-wrap">{yours ?? <em>Not answered</em>}</dd>
        {expected ? (
          <>
            <dt className="text-foreground-secondary">Correct answer</dt>
            <dd>{expected}</dd>
          </>
        ) : null}
        {r.expected.accepted && r.expected.accepted.length > 0 ? (
          <>
            <dt className="text-foreground-secondary">Accepted answers</dt>
            <dd>{r.expected.accepted.join(", ")}</dd>
          </>
        ) : null}
        {r.expected.modelAnswer ? (
          <>
            <dt className="text-foreground-secondary">Model answer</dt>
            <dd className="whitespace-pre-wrap">{r.expected.modelAnswer}</dd>
          </>
        ) : null}
      </dl>

      {r.criteria ? (
        <div className="flex flex-col gap-1 text-sm">
          <h3 className="text-xs font-semibold tracking-wide text-foreground-secondary uppercase">
            Rubric
          </h3>
          <ul className="flex flex-col gap-1">
            {r.criteria.map((c) => (
              <li key={c.id} className="flex flex-wrap gap-x-2">
                <span
                  className={cn(
                    "font-medium",
                    c.judgement === "MET" && "text-success",
                    c.judgement === "NOT_MET" && "text-danger",
                  )}
                >
                  {c.judgement === "MET"
                    ? "Met"
                    : c.judgement === "PARTIAL"
                      ? "Partly met"
                      : "Not met"}
                </span>
                <span>{c.criterion}</span>
                <span className="text-foreground-secondary">· {c.reason}</span>
              </li>
            ))}
          </ul>
        </div>
      ) : null}

      {r.feedback ? (
        <div className="flex flex-col gap-2 rounded-md bg-surface-2 p-3 text-sm">
          <div className="flex items-center justify-between gap-2">
            <span className="font-medium">Feedback</span>
            {ai ? (
              <span className="flex items-center gap-2 text-xs text-foreground-secondary">
                <span className="inline-flex items-center gap-1 font-medium text-ai">
                  <Sparkles className="size-3.5" aria-hidden="true" />
                  AI-evaluated · {r.grader}
                </span>
                {r.confidence ? (
                  <span title="Automatic evaluation can be wrong. If you disagree, mark it, and it won't count toward your progress estimate.">
                    confidence: {CONFIDENCE[r.confidence] ?? r.confidence.toLowerCase()}
                  </span>
                ) : null}
              </span>
            ) : null}
          </div>
          <p>
            <span className="font-medium">What you got right: </span>
            {r.feedback.didWell}
          </p>
          <p>
            <span className="font-medium">What to improve: </span>
            {r.feedback.improve}
          </p>
          <p>
            <span className="font-medium">Key idea: </span>
            {r.feedback.keyIdea}
          </p>
          {r.misconception ? (
            <p>
              <span className="font-medium">It looks like you might think: </span>
              {r.misconception}
            </p>
          ) : null}
        </div>
      ) : null}

      <div className="text-sm">
        <span className="font-medium">Why: </span>
        <AiMarkdown
          markdown={r.explanation}
          resolvePath={(id) => paths.get(id)}
          className="inline [&_p]:inline"
        />
      </div>
      {r.evidence.length > 0 ? (
        <div className="flex flex-wrap items-center gap-2 text-xs">
          <span className="text-foreground-secondary">See it in your code:</span>
          {r.evidence.map((e) => (
            <Link
              key={e.marker}
              href={codeHref(projectId, {
                path: e.path,
                startLine: e.startLine,
                endLine: e.endLine,
              })}
              className="rounded-full bg-surface-2 px-2 py-0.5 font-mono hover:bg-surface-1"
              aria-label={`${e.path.split("/").pop()}:${e.startLine}–${e.endLine}, source: ${e.path} lines ${e.startLine} to ${e.endLine}`}
            >
              {e.path.split("/").pop()}:{e.startLine}–{e.endLine}
            </Link>
          ))}
        </div>
      ) : null}

      {r.status === "GRADED" ? (
        r.disputed ? (
          <div className="flex flex-wrap items-center gap-2 text-sm">
            <Flag className="size-4" aria-hidden="true" />
            <span>
              Disputed: excluded from your progress
              {r.disputeReason ? ` (“${r.disputeReason}”)` : ""}.
            </span>
            <Button
              size="sm"
              variant="ghost"
              onClick={() => dispute.mutate({ questionId: r.questionId, disputed: false })}
              disabled={dispute.isPending}
            >
              Withdraw
            </Button>
          </div>
        ) : disputing ? (
          <form
            className="flex flex-col gap-2"
            onSubmit={(e) => {
              e.preventDefault();
              dispute.mutate(
                { questionId: r.questionId, disputed: true, reason: reason.trim() || undefined },
                { onSuccess: () => setDisputing(false) },
              );
            }}
          >
            <label htmlFor={`dispute-${r.questionId}`} className="text-sm">
              Why do you disagree? (optional)
            </label>
            <textarea
              id={`dispute-${r.questionId}`}
              rows={2}
              maxLength={500}
              value={reason}
              onChange={(e) => setReason(e.target.value)}
              className="rounded-md border border-border bg-surface-1 p-2 text-sm"
            />
            <div className="flex gap-2">
              <Button type="submit" size="sm" disabled={dispute.isPending}>
                Mark as disputed
              </Button>
              <Button type="button" size="sm" variant="ghost" onClick={() => setDisputing(false)}>
                Cancel
              </Button>
            </div>
          </form>
        ) : (
          <Button size="sm" variant="ghost" className="w-fit" onClick={() => setDisputing(true)}>
            <Flag aria-hidden="true" /> I disagree
          </Button>
        )
      ) : null}
      {dispute.isError ? <ErrorState error={dispute.error} /> : null}
    </article>
  );
}

function Actions({
  projectId,
  quizId,
  topicId,
}: {
  projectId: string;
  quizId: string;
  topicId: string | null;
}) {
  const router = useRouter();
  const retry = useStartAttempt();
  return (
    <footer className="flex flex-wrap items-start gap-2 border-t border-border pt-4">
      <Button
        onClick={() =>
          retry.mutate(quizId, { onSuccess: () => router.push(runnerHref(projectId, quizId)) })
        }
        disabled={retry.isPending}
      >
        Retry this quiz
      </Button>
      {topicId ? (
        <>
          <QuizGenerator
            projectId={projectId}
            topicId={topicId}
            label="New questions"
            variant="secondary"
          />
          <Button asChild variant="secondary">
            <Link href={`/projects/${projectId}/learn/topics/${topicId}`}>Back to lesson</Link>
          </Button>
        </>
      ) : null}
      <Button asChild variant="ghost">
        <Link href={`/projects/${projectId}/practice`}>Practice Lab</Link>
      </Button>
      {retry.isError ? <ErrorState error={retry.error} className="w-full" /> : null}
    </footer>
  );
}
