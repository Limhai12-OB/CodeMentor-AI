"use client";

import { TriangleAlert } from "lucide-react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { useEffect, useState } from "react";
import { ErrorState } from "@/components/common/ErrorState";
import { JobProgress, type JobProgressStatus } from "@/components/common/JobProgress";
import { Button } from "@/components/ui/button";
import { useAiAvailability } from "@/features/ai/useAiAvailability";
import { useCancelJob, useJob } from "@/features/jobs/useJob";
import { useCreateQuiz, useCreateWeakAreasQuiz } from "./api";

const STAGES = ["Gathering code", "Writing", "Checking", "Verifying", "Saving"];
const STAGE_NAME: Record<string, string> = {
  CONTEXT: "Gathering code",
  GENERATING: "Writing",
  VALIDATING: "Checking",
  VERIFYING: "Verifying",
  REGENERATING: "Verifying",
  SAVING: "Saving",
};

export function runnerHref(projectId: string, quizId: string): string {
  return `/projects/${projectId}/practice/quizzes/${quizId}`;
}

/**
 * Starts quiz generation for a topic (or, without a topic, on the learner's weak areas, FR-099)
 * and follows the job (stages, cancel). On success it opens the runner; on failure it shows why
 * (E13) with Try again and the AI settings.
 */
export function QuizGenerator({
  projectId,
  topicId,
  label,
  variant = "default",
  resumeJobId,
}: {
  projectId: string;
  /** Null: a weak-areas quiz across topics. */
  topicId: string | null;
  label: string;
  variant?: "default" | "secondary";
  /** A generation already running for this topic (e.g. started before a reload). */
  resumeJobId?: string | null;
}) {
  const router = useRouter();
  const ai = useAiAvailability();
  const topicQuiz = useCreateQuiz(topicId ?? "");
  const weakQuiz = useCreateWeakAreasQuiz(projectId);
  const create = topicId === null ? weakQuiz : topicQuiz;
  const [started, setStarted] = useState<{ jobId: string; quizId: string } | null>(null);
  const jobId = started?.jobId ?? resumeJobId ?? null;
  const job = useJob(jobId);
  const cancel = useCancelJob();
  const status = job.data?.status;

  const quizId = started?.quizId ?? job.data?.resultRef?.id ?? null;
  useEffect(() => {
    if (status === "SUCCEEDED" && quizId) router.push(runnerHref(projectId, quizId));
  }, [status, quizId, projectId, router]);

  const start = () =>
    create.mutate(
      { questionCount: 5 },
      { onSuccess: (r) => setStarted({ jobId: r.job.id, quizId: r.quizId }) },
    );

  if (jobId && job.data && (status === "QUEUED" || status === "RUNNING" || status === "CANCELLING"))
    return (
      <JobProgress
        title="Writing your quiz"
        stages={STAGES}
        currentStage={job.data.stage ? (STAGE_NAME[job.data.stage] ?? null) : null}
        status={job.data.status as JobProgressStatus}
        progress={job.data.progress}
        message={job.data.message}
        elapsedMs={job.data.elapsedMs}
        etaMs={job.data.etaMs}
        onCancel={() => cancel.mutate(jobId)}
        cancelLabel="Cancel"
        className="w-full"
      />
    );

  const reason = ai.reason("QUIZ_GENERATION");
  return (
    <div className="flex flex-col items-end gap-2">
      {status === "FAILED" && job.data?.error ? (
        <div
          role="alert"
          className="flex w-full items-start gap-2 rounded-lg border border-danger/40 bg-danger-subtle p-3 text-sm"
        >
          <TriangleAlert className="mt-0.5 size-4 shrink-0 text-danger" aria-hidden="true" />
          <div className="space-y-1">
            <p className="font-semibold">Couldn&apos;t create a reliable quiz</p>
            <p>{job.data.error.detail}</p>
            {job.data.error.hint ? (
              <p className="text-foreground-secondary">{job.data.error.hint}</p>
            ) : null}
            <Link href="/settings/ai" className="text-primary underline-offset-2 hover:underline">
              Open AI settings
            </Link>
          </div>
        </div>
      ) : null}
      {create.isError ? (
        <ErrorState title="Couldn't start the quiz" error={create.error} className="w-full" />
      ) : null}
      <Button
        size="sm"
        variant={variant}
        onClick={start}
        disabled={create.isPending || ai.state === "checking" || reason !== null}
        title={reason ?? undefined}
      >
        {status === "FAILED" ? "Try again" : label}
      </Button>
      {reason && ai.state !== "checking" ? (
        <p className="text-xs text-foreground-secondary">{reason}</p>
      ) : null}
    </div>
  );
}
