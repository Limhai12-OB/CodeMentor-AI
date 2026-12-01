"use client";

import type { ReactNode } from "react";
import { PAGE_HEADING_ATTR } from "@/components/common/PageHeader";
import { StatusBadge } from "@/components/common/StatusBadge";
import type { Schemas } from "@/lib/api/client";
import { formatBytes } from "@/lib/format";
import { cn } from "@/lib/utils";
import { useProject, type ProjectDetail } from "./api";
import { ProjectNav } from "./ProjectNav";
import { STATUS } from "./ProjectsPage";

/** Shared page frame for every project tab: same width, padding and spacing everywhere. */
export const PROJECT_PAGE = "mx-auto flex w-full max-w-[1400px] flex-col gap-5 px-4 py-6 sm:px-8";

interface ProjectHeaderProps {
  projectId: string;
  /** The tab's name, read by screen readers after the project name ("petshop, Practice"). */
  section?: string;
  /** Actions for this tab, shown on the right of the project name. */
  actions?: ReactNode;
  /** A more current status than the project's own (the Overview passes the analysis status). */
  projectStatus?: Schemas["AnalysisStatus"]["projectStatus"];
  /** Smaller header for full-height workspaces (Code, Tutor). */
  compact?: boolean;
  className?: string;
}

/**
 * The project's identity (name, status, source, size) and its section tabs, identical on every
 * project tab so nothing moves when you switch tabs. The name is the page's `h1`; the section name
 * is part of its accessible name, and focus moves to it after navigation.
 */
export function ProjectHeader({
  projectId,
  section,
  actions,
  projectStatus,
  compact,
  className,
}: ProjectHeaderProps) {
  const project = useProject(projectId);
  const p = project.data;
  return (
    <div className={cn("flex flex-col", compact ? "gap-2" : "gap-4", className)}>
      <header className="flex flex-wrap items-center justify-between gap-x-4 gap-y-3">
        <div className="flex min-w-0 items-center gap-3">
          <ProjectMark name={p?.name} compact={compact} />
          <div className="min-w-0">
            <h1
              {...{ [PAGE_HEADING_ATTR]: "" }}
              tabIndex={-1}
              className={cn(
                "truncate font-semibold tracking-tight text-foreground focus:outline-none",
                compact ? "text-lg" : "text-2xl",
              )}
            >
              {!p ? (
                <>
                  <span className="sr-only">{section ?? "Project"}</span>
                  <span
                    aria-hidden="true"
                    className="inline-block h-7 w-48 animate-pulse rounded-md bg-muted align-middle"
                  />
                </>
              ) : section ? (
                <>
                  <span className="sr-only">{`${p.name}, ${section}`}</span>
                  <span aria-hidden="true">{p.name}</span>
                </>
              ) : (
                p.name
              )}
            </h1>
            {p && !compact ? <ProjectFacts project={p} status={projectStatus ?? p.status} /> : null}
          </div>
        </div>
        {actions ? (
          <div className="flex shrink-0 flex-wrap items-center gap-2">{actions}</div>
        ) : null}
      </header>
      <ProjectNav projectId={projectId} />
    </div>
  );
}

function ProjectMark({ name, compact }: { name?: string; compact?: boolean }) {
  return (
    <span
      aria-hidden="true"
      className={cn(
        "grid shrink-0 place-items-center rounded-lg bg-primary-subtle font-semibold text-primary ring-1 ring-primary/25",
        compact ? "size-8 text-sm" : "size-11 text-lg",
      )}
    >
      {(name ?? "").trim().charAt(0).toUpperCase() || "·"}
    </span>
  );
}

function ProjectFacts({ project, status }: { project: ProjectDetail; status: string }) {
  const s = STATUS[status as keyof typeof STATUS] ?? STATUS.READY;
  return (
    <p className="mt-1 flex flex-wrap items-center gap-x-2 gap-y-1 text-sm text-foreground-secondary">
      <StatusBadge kind={s.kind} label={s.label} />
      <span>
        {project.sourceType === "GITHUB" ? "GitHub" : "ZIP"}
        {project.source?.ref ? ` · ${project.source.ref}` : ""}
        {project.source?.commitSha ? ` @ ${project.source.commitSha.slice(0, 7)}` : ""}
      </span>
      <span aria-hidden="true">·</span>
      <span>imported {new Date(project.createdAt).toLocaleDateString()}</span>
      <span aria-hidden="true">·</span>
      <span>{formatBytes(project.sizeBytes)}</span>
    </p>
  );
}

/** One line under the tabs saying what this tab is for. */
export function SectionIntro({ children }: { children: ReactNode }) {
  return <p className="-mt-1 text-sm text-foreground-secondary">{children}</p>;
}
