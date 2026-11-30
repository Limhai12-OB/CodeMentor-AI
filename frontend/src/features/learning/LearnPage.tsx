"use client";

import { useQueryClient } from "@tanstack/react-query";
import { FileQuestion, History, RefreshCw, TriangleAlert } from "lucide-react";
import Link from "next/link";
import { useSearchParams } from "next/navigation";
import { useEffect, useState } from "react";
import { ConfirmDialog } from "@/components/common/ConfirmDialog";
import { EmptyState } from "@/components/common/EmptyState";
import { ErrorState } from "@/components/common/ErrorState";
import { JobProgress, type JobProgressStatus } from "@/components/common/JobProgress";
import { PageHeader } from "@/components/common/PageHeader";
import { Button } from "@/components/ui/button";
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuTrigger,
} from "@/components/ui/dropdown-menu";
import { Skeleton } from "@/components/ui/skeleton";
import { ApiError } from "@/lib/api/client";
import { queryKeys } from "@/lib/query/client";
import { isTerminal, useCancelJob, useJob } from "@/features/jobs/useJob";
import { ProjectNav } from "@/features/projects/ProjectNav";
import { useProject } from "@/features/projects/api";
import {
  useActivePath,
  useGeneratePath,
  useLearnerProfile,
  usePath,
  usePaths,
  type LearnerProfileInput,
  type PathDetail,
} from "./api";
import { LearningMap } from "./LearningMap";
import { Onboarding } from "./Onboarding";

const STAGES = ["Concepts", "Outline", "Topics", "Validating"];
const STAGE_NAME: Record<string, string> = {
  CONCEPTS: "Concepts",
  OUTLINE: "Outline",
  TOPICS: "Topics",
  VALIDATING: "Validating",
};

function duration(minutes: number): string {
  const h = Math.floor(minutes / 60);
  const m = minutes % 60;
  return h > 0 ? `${h}h ${m}m` : `${m}m`;
}

/**
 * S4 Learn (FR-051–FR-061): onboarding → generation progress (E10) → Learning Map; regenerate with
 * confirmation (old path archived with its progress, FR-061); path history (read-only, E25).
 */
export function LearnPage({ projectId }: { projectId: string }) {
  const params = useSearchParams();
  const archivedId = params.get("path");
  const topicParam = params.get("topic");
  // Return path from a learning link (P6-16); only links back into this project's Code workspace.
  const from = params.get("from");
  const returnTo = from && from.startsWith(`/projects/${projectId}/code`) ? from : null;
  const client = useQueryClient();
  const project = useProject(projectId);
  const profile = useLearnerProfile(projectId);
  const active = useActivePath(projectId);
  const paths = usePaths(projectId);
  const generate = useGeneratePath(projectId);
  const cancel = useCancelJob();
  const [jobId, setJobId] = useState<string | null>(null);
  const [editing, setEditing] = useState(false);
  const [confirming, setConfirming] = useState<LearnerProfileInput | null>(null);

  // A generation started earlier (e.g. before a reload) is resumed in the view.
  const generating = paths.data?.find((p) => p.status === "GENERATING");
  const followed = jobId ?? generating?.generationJobId ?? null;
  const job = useJob(followed);
  const done = isTerminal(job.data);
  useEffect(() => {
    if (done) {
      void client.invalidateQueries({ queryKey: queryKeys.projects.activePath(projectId) });
      void client.invalidateQueries({ queryKey: queryKeys.projects.paths(projectId) });
    }
  }, [done, client, projectId]);

  const start = (input: LearnerProfileInput, replaceActive: boolean) =>
    generate.mutate(
      { profile: input, replaceActive },
      {
        onSuccess: (started) => {
          setJobId(started.job.id);
          setEditing(false);
        },
      },
    );

  if (
    project.isError &&
    project.error instanceof ApiError &&
    project.error.code === "PROJECT_NOT_FOUND"
  ) {
    return (
      <EmptyState
        icon={FileQuestion}
        title="This project doesn't exist anymore"
        description="It may have been deleted."
        action={
          <Link href="/projects" className="text-primary hover:underline">
            Go to My Projects
          </Link>
        }
        className="m-6"
      />
    );
  }

  const running = followed !== null && job.data !== undefined && !done;
  const failed = followed !== null && job.data?.status === "FAILED";
  const path = active.data;

  return (
    <div className="mx-auto flex w-full max-w-[1400px] flex-col gap-4 px-4 py-6 sm:px-6">
      <PageHeader
        title={project.data ? `Learn ${project.data.name}` : "Learn"}
        description={
          path ? <PathFacts path={path} /> : "A learning path built from this project's own code."
        }
        actions={
          path && !archivedId && !running ? (
            <div className="flex flex-wrap gap-2">
              <HistoryMenu
                projectId={projectId}
                paths={(paths.data ?? []).filter((p) => p.status === "ARCHIVED")}
              />
              <Button variant="secondary" onClick={() => setEditing(true)}>
                <RefreshCw aria-hidden="true" /> Regenerate
              </Button>
            </div>
          ) : undefined
        }
      />
      <ProjectNav projectId={projectId} />
      {returnTo ? (
        <Link
          href={returnTo}
          className="inline-flex w-fit items-center gap-1 rounded-full bg-surface-2 px-3 py-1 text-xs hover:bg-surface-1"
        >
          ← Back to code
        </Link>
      ) : null}

      {archivedId ? (
        <ArchivedPath projectId={projectId} pathId={archivedId} />
      ) : running ? (
        <JobProgress
          title="Generating your learning path"
          stages={STAGES}
          currentStage={job.data?.stage ? (STAGE_NAME[job.data.stage] ?? null) : null}
          status={job.data!.status as JobProgressStatus}
          progress={job.data?.progress}
          message={job.data?.message}
          elapsedMs={job.data?.elapsedMs}
          etaMs={job.data?.etaMs}
          onCancel={() => followed && cancel.mutate(followed)}
          cancelLabel="Cancel generation"
        />
      ) : profile.isPending || active.isPending ? (
        <Skeleton className="h-64" />
      ) : profile.isError || active.isError ? (
        <ErrorState error={profile.error ?? active.error} onRetry={() => void active.refetch()} />
      ) : !path || editing ? (
        <div className="flex flex-col gap-4">
          {failed && job.data?.error ? (
            <div
              role="alert"
              className="flex items-start gap-2 rounded-lg border border-danger/40 bg-danger-subtle p-3 text-sm"
            >
              <TriangleAlert className="mt-0.5 size-4 shrink-0 text-danger" aria-hidden="true" />
              <div>
                <p className="font-semibold">Couldn&apos;t generate a learning path</p>
                <p>{job.data.error.detail}</p>
                {job.data.error.hint ? (
                  <p className="text-foreground-secondary">{job.data.error.hint}</p>
                ) : null}
                {path ? (
                  <p className="text-foreground-secondary">Your current path is unchanged.</p>
                ) : null}
              </div>
            </div>
          ) : null}
          {generate.isError ? (
            <ErrorState title="Couldn't start generation" error={generate.error} />
          ) : null}
          <p className="text-sm text-foreground-secondary">
            {path
              ? "Adjust your answers and generate a new path. The current path is archived with its progress."
              : "Answer a few quick questions and CodeMentor builds a path from this project. About a minute."}
          </p>
          <Onboarding
            projectId={projectId}
            profile={profile.data!}
            submitting={generate.isPending}
            submitLabel={
              failed ? "Try again" : path ? "Generate new path" : "Generate learning path"
            }
            onSubmit={(input) => (path ? setConfirming(input) : start(input, false))}
            onCancel={path ? () => setEditing(false) : undefined}
          />
        </div>
      ) : (
        <LearningMap
          projectId={projectId}
          path={path}
          readOnly={false}
          initialTopicId={topicParam}
        />
      )}

      <ConfirmDialog
        open={confirming !== null}
        onOpenChange={(open) => (!open ? setConfirming(null) : undefined)}
        title="Replace your learning path?"
        description="The current path is archived with its progress. You can still open it from Path history."
        confirmLabel="Generate new path"
        onConfirm={() => {
          if (confirming) start(confirming, true);
          setConfirming(null);
        }}
      />
    </div>
  );
}

function PathFacts({ path }: { path: PathDetail }) {
  return (
    <span>
      {path.completedTopics}/{path.topicCount} topics · ~{duration(path.estMinutesRemaining)} left
      {path.model ? ` · generated with ${path.model}` : ""}
    </span>
  );
}

function HistoryMenu({
  projectId,
  paths,
}: {
  projectId: string;
  paths: { id: string; createdAt: string; completedTopics: number; topicCount: number }[];
}) {
  if (paths.length === 0) return null;
  return (
    <DropdownMenu>
      <DropdownMenuTrigger asChild>
        <Button variant="ghost">
          <History aria-hidden="true" /> Path history
        </Button>
      </DropdownMenuTrigger>
      <DropdownMenuContent align="end">
        {paths.map((p) => (
          <DropdownMenuItem key={p.id} asChild>
            <Link href={`/projects/${projectId}/learn?path=${p.id}`}>
              {new Date(p.createdAt).toLocaleDateString()} · {p.completedTopics}/{p.topicCount}{" "}
              topics
            </Link>
          </DropdownMenuItem>
        ))}
      </DropdownMenuContent>
    </DropdownMenu>
  );
}

function ArchivedPath({ projectId, pathId }: { projectId: string; pathId: string }) {
  const path = usePath(pathId);
  if (path.isPending) return <Skeleton className="h-64" />;
  if (path.isError) return <ErrorState error={path.error} onRetry={() => void path.refetch()} />;
  const readOnly = path.data.status !== "ACTIVE";
  return (
    <div className="flex flex-col gap-4">
      {readOnly ? (
        <div
          role="status"
          className="flex flex-wrap items-center justify-between gap-2 rounded-lg border border-info/40 bg-info-subtle px-3 py-2 text-sm"
        >
          You&apos;re viewing an archived path ({path.data.completedTopics}/{path.data.topicCount}{" "}
          topics completed). It&apos;s read-only.
          <Link
            href={`/projects/${projectId}/learn`}
            className="text-primary underline underline-offset-2"
          >
            Go to active path
          </Link>
        </div>
      ) : null}
      <LearningMap projectId={projectId} path={path.data} readOnly={readOnly} />
    </div>
  );
}
