"use client";

import { FileQuestion, FileX, ShieldAlert } from "lucide-react";
import Link from "next/link";
import { useEffect, useRef, useState } from "react";
import { EmptyState } from "@/components/common/EmptyState";
import { ErrorState } from "@/components/common/ErrorState";
import { PageHeader } from "@/components/common/PageHeader";
import { StatusBadge } from "@/components/common/StatusBadge";
import { Skeleton } from "@/components/ui/skeleton";
import { ApiError } from "@/lib/api/client";
import { formatBytes } from "@/lib/format";
import { useFileContent, useMarkOpened, useProject, type FileContent } from "./api";
import { FileTree } from "./FileTree";
import { HighlightedLines } from "./HighlightedLines";
import { ProjectNav } from "./ProjectNav";
import { STATUS } from "./ProjectsPage";

const IGNORE_REASONS: Record<string, string> = {
  DEFAULT_RULE: "dependencies or build output",
  GITIGNORE: "listed in .gitignore",
  TOO_LARGE: "larger than 1 MB",
  OUT_OF_FOCUS: "outside the focus folders",
  BINARY: "binary file",
};

/**
 * Minimal project files page (P3-16): file tree and a plain-text viewer that never shows sensitive
 * content (FR-015). Monaco, symbols and explanations arrive in Phase 6. `?path=&from=&to=` opens a
 * file with a range marked (links from Search).
 */
export function ProjectFiles({
  projectId,
  initialPath = null,
  range,
}: {
  projectId: string;
  initialPath?: string | null;
  range?: { from: number | null; to: number | null };
}) {
  const project = useProject(projectId);
  const opened = useMarkOpened();
  const [selected, setSelected] = useState<string | null>(initialPath);
  const markOpened = opened.mutate;

  useEffect(() => {
    markOpened(projectId);
  }, [projectId, markOpened]);

  if (project.isPending) return <Skeleton className="m-6 h-64" />;
  if (project.isError) {
    const gone = project.error instanceof ApiError && project.error.code === "PROJECT_NOT_FOUND";
    return gone ? (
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
    ) : (
      <ErrorState error={project.error} onRetry={() => void project.refetch()} className="m-6" />
    );
  }
  const p = project.data;
  return (
    <div className="mx-auto flex w-full max-w-[1400px] flex-col gap-4 px-4 py-6 sm:px-6">
      <PageHeader
        title={p.name}
        description={
          <span className="flex flex-wrap items-center gap-2">
            <StatusBadge kind={STATUS[p.status].kind} label={STATUS[p.status].label} />
            <span>
              {p.counts.files.toLocaleString()} files · {p.counts.sourceFiles.toLocaleString()}{" "}
              source · {p.counts.ignored.toLocaleString()} ignored ·{" "}
              {p.counts.sensitive.toLocaleString()} sensitive
            </span>
            {p.languages.length > 0 ? (
              <span>· {p.languages.map((l) => l.language).join(", ")}</span>
            ) : null}
          </span>
        }
      />
      <ProjectNav projectId={projectId} />
      <div className="grid min-h-[60vh] gap-4 md:grid-cols-[minmax(220px,320px)_1fr]">
        <nav
          aria-label="File explorer"
          className="overflow-auto rounded-lg border border-border bg-surface-1 p-2"
        >
          <FileTree
            projectId={projectId}
            selected={selected}
            onSelect={(n) => setSelected(n.path)}
          />
        </nav>
        <section
          aria-label="File viewer"
          className="min-w-0 overflow-hidden rounded-lg border border-border bg-surface-1"
        >
          {selected ? (
            <Viewer
              projectId={projectId}
              path={selected}
              range={selected === initialPath ? range : undefined}
            />
          ) : (
            <p className="p-6 text-sm text-foreground-secondary">Select a file to view it.</p>
          )}
        </section>
      </div>
    </div>
  );
}

function Viewer({
  projectId,
  path,
  range,
}: {
  projectId: string;
  path: string;
  range?: { from: number | null; to: number | null };
}) {
  const content = useFileContent(projectId, path);
  if (content.isPending) return <Skeleton className="m-4 h-40" />;
  if (content.isError)
    return (
      <ErrorState error={content.error} onRetry={() => void content.refetch()} className="m-4" />
    );
  const f = content.data;
  return (
    <div className="flex h-full flex-col">
      <header className="flex flex-wrap items-center gap-2 border-b border-border px-4 py-2 text-sm">
        <span className="font-mono">{f.path}</span>
        <span className="text-foreground-muted">
          {formatBytes(f.sizeBytes)}
          {f.language ? ` · ${f.language}` : ""}
          {f.lineCount ? ` · ${f.lineCount} lines` : ""}
        </span>
        {f.maskedRanges.length > 0 ? (
          <StatusBadge
            kind="warning"
            label={`${f.maskedRanges.length} secret value${f.maskedRanges.length > 1 ? "s" : ""} masked`}
          />
        ) : null}
      </header>
      <Body file={f} range={range} />
    </div>
  );
}

function Body({
  file,
  range,
}: {
  file: FileContent;
  range?: { from: number | null; to: number | null };
}) {
  if (file.sensitive) {
    return (
      <EmptyState
        icon={ShieldAlert}
        title="Sensitive: content hidden"
        description={
          <>
            This file looks like it contains secrets ({file.sensitiveReason}). It is never shown,
            indexed, or sent to an AI model.{" "}
            <Link href="/settings/privacy" className="text-primary underline underline-offset-2">
              Why?
            </Link>
          </>
        }
        className="m-4"
      />
    );
  }
  if (file.binary || file.tooLarge || file.content === null) {
    return (
      <EmptyState
        icon={FileX}
        title={file.binary ? "Binary file" : "File too large to display"}
        description={
          file.binary
            ? "Binary files can't be shown as text."
            : `Files over 1 MB aren't displayed or analyzed (${IGNORE_REASONS.TOO_LARGE}).`
        }
        className="m-4"
      />
    );
  }
  return <ScrolledLines path={file.path} content={file.content} range={range} />;
}

function ScrolledLines({
  path,
  content,
  range,
}: {
  path: string;
  content: string;
  range?: { from: number | null; to: number | null };
}) {
  const ref = useRef<HTMLPreElement>(null);
  const from = range?.from ?? null;
  const to = range?.to ?? range?.from ?? null;
  useEffect(() => {
    if (from)
      ref.current?.querySelector(`[data-line="${from}"]`)?.scrollIntoView?.({ block: "center" });
  }, [from]);
  return <HighlightedLines ref={ref} path={path} content={content} from={from} to={to} />;
}
