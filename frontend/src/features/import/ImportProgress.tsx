"use client";

import { FileWarning, ShieldAlert } from "lucide-react";
import Link from "next/link";
import { JobProgress, type JobProgressStatus } from "@/components/common/JobProgress";
import { Button } from "@/components/ui/button";
import { isTerminal, useCancelJob, useJob } from "@/features/jobs/useJob";

/** Titles per failure code (SCREEN_SPECIFICATION.md S2 "Validation failure", E14/E15). */
const FAILURE_TITLES: Record<string, string> = {
  ZIP_UNSAFE_PATH: "Unsafe path in archive",
  ZIP_BOMB_SUSPECTED: "Suspicious archive (possible zip bomb)",
  ZIP_TOO_LARGE: "Archive too large when extracted",
  ZIP_TOO_MANY_ENTRIES: "Too many files in archive",
  ZIP_INVALID: "Not a valid ZIP archive",
  ZIP_EMPTY: "The archive is empty",
  IMPORT_TOO_LARGE: "Archive too large",
  GITHUB_NOT_FOUND: "Repository not found or private",
  GITHUB_RATE_LIMITED: "GitHub rate limit reached",
  GITHUB_UNAVAILABLE: "GitHub unavailable",
  STORAGE_FULL: "Not enough disk space",
};

const STAGES = ["Extract", "Scan", "Analyze", "Index"];
const STAGE_NAMES: Record<string, string> = {
  EXTRACTING: "Extract",
  SCANNING: "Scan",
  ANALYZING: "Analyze",
  INDEXING: "Index",
};
/** Stages after which a stopped import keeps the project (REPOSITORY_PROCESSING §9). */
const KEEPS_PROJECT = new Set(["ANALYZING", "INDEXING"]);

/** Processing view after an import starts (S2): stage stepper, counters, notes, cancel. */
export function ImportProgress({
  jobId,
  projectId,
  name,
  onRestart,
}: {
  jobId: string;
  projectId: string;
  name: string;
  onRestart: () => void;
}) {
  const job = useJob(jobId);
  const cancel = useCancelJob();
  const data = job.data;

  if (!data) {
    return <p role="status">Starting import…</p>;
  }

  if (data.status === "FAILED") {
    const code = data.error?.code ?? "INTERNAL_ERROR";
    return (
      <div
        role="alert"
        className="space-y-3 rounded-lg border border-danger/40 bg-danger-subtle p-4"
      >
        <p className="flex items-center gap-2 font-semibold text-foreground">
          <FileWarning className="size-4 text-danger" aria-hidden="true" />
          {FAILURE_TITLES[code] ?? "Import failed"}
          {data.stage ? (
            <span className="text-sm font-normal text-foreground-secondary">
              during {STAGE_NAMES[data.stage] ?? data.stage}
            </span>
          ) : null}
        </p>
        <p className="text-sm text-foreground">{data.error?.detail}</p>
        {data.error?.hint ? (
          <p className="text-sm text-foreground-secondary">{data.error.hint}</p>
        ) : null}
        <p className="text-xs text-foreground-muted">
          {data.stage === "INDEXING"
            ? "The files and analysis were kept; search is limited until the index is rebuilt."
            : "Nothing from this archive was kept."}{" "}
          Error code {code} · job {data.id}
        </p>
        <div className="flex flex-wrap gap-2">
          {data.stage === "INDEXING" ? (
            <Button asChild>
              <Link href={`/projects/${projectId}`}>Open project</Link>
            </Button>
          ) : null}
          <Button variant={data.stage === "INDEXING" ? "secondary" : "default"} onClick={onRestart}>
            Import another
          </Button>
        </div>
      </div>
    );
  }

  if (data.status === "CANCELLED") {
    return (
      <div role="status" className="space-y-3">
        {data.stage && KEEPS_PROJECT.has(data.stage) ? (
          <p>
            Import stopped during {STAGE_NAMES[data.stage]}. The files were kept and the project is
            partly ready; you can re-run analysis from its overview.
          </p>
        ) : (
          <p>Import cancelled. Nothing from it was kept.</p>
        )}
        <div className="flex flex-wrap gap-2">
          {data.stage && KEEPS_PROJECT.has(data.stage) ? (
            <Button asChild>
              <Link href={`/projects/${projectId}`}>Open project</Link>
            </Button>
          ) : null}
          <Button variant="secondary" onClick={onRestart}>
            Import another
          </Button>
        </div>
      </div>
    );
  }

  const counters = data.counters ?? {};
  const done = data.status === "SUCCEEDED";
  return (
    <div className="space-y-3">
      <JobProgress
        title={name}
        stages={STAGES}
        currentStage={data.stage ? (STAGE_NAMES[data.stage] ?? null) : null}
        status={data.status as JobProgressStatus}
        progress={data.progress}
        message={data.message}
        elapsedMs={data.elapsedMs}
        etaMs={data.etaMs}
        onCancel={isTerminal(data) ? undefined : () => cancel.mutate(jobId)}
        cancelLabel="Cancel import"
      />
      <ul className="space-y-1 text-sm text-foreground-secondary">
        {counters.sensitiveFiles ? (
          <li className="flex items-center gap-2">
            <ShieldAlert className="size-4 text-warning" aria-hidden="true" />
            {counters.sensitiveFiles} sensitive file{counters.sensitiveFiles === 1 ? "" : "s"}{" "}
            detected: content hidden and excluded from AI
          </li>
        ) : null}
        {counters.ignoredFiles ? (
          <li>
            {counters.ignoredFiles} files ignored (dependencies, build output, binaries, .gitignore)
          </li>
        ) : null}
        {counters.chunksTotal ? (
          <li>
            Search index built: {counters.chunksTotal} sections. Semantic search finishes in the
            background.
          </li>
        ) : null}
        {!done ? <li>You can leave this page. Processing continues in the background.</li> : null}
      </ul>
      {cancel.isError ? (
        <p role="alert" className="text-sm text-danger">
          {cancel.error.message}
        </p>
      ) : null}
      {done ? (
        <div className="flex flex-wrap gap-2">
          <Button asChild>
            <Link href={`/projects/${projectId}`}>Open project</Link>
          </Button>
          <Button variant="secondary" onClick={onRestart}>
            Import another
          </Button>
        </div>
      ) : null}
    </div>
  );
}
