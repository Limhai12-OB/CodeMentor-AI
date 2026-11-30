"use client";

import { FileQuestion, Loader2, Search, ShieldAlert, TriangleAlert } from "lucide-react";
import dynamic from "next/dynamic";
import Link from "next/link";
import { useCallback, useEffect, useState } from "react";
import { EmptyState } from "@/components/common/EmptyState";
import { ErrorState } from "@/components/common/ErrorState";
import { JobProgress, type JobProgressStatus } from "@/components/common/JobProgress";
import { PageHeader } from "@/components/common/PageHeader";
import { StatusBadge } from "@/components/common/StatusBadge";
import { Button } from "@/components/ui/button";
import { Popover, PopoverContent, PopoverTrigger } from "@/components/ui/popover";
import {
  Sheet,
  SheetContent,
  SheetDescription,
  SheetHeader,
  SheetTitle,
} from "@/components/ui/sheet";
import { Skeleton } from "@/components/ui/skeleton";
import { ApiError, type Schemas } from "@/lib/api/client";
import { formatBytes } from "@/lib/format";
import { cn } from "@/lib/utils";
import { useMarkOpened, useProject, type ProjectDetail } from "@/features/projects/api";
import { ProjectNav } from "@/features/projects/ProjectNav";
import { STATUS } from "@/features/projects/ProjectsPage";
import { codeHref } from "@/features/search/links";
import { NarrativeCard } from "./NarrativeCard";
import {
  useModuleFiles,
  useOverview,
  useTriggerAnalysis,
  type ModuleNodeView,
  type OverviewView,
  type TechnologyView,
} from "./api";
import { LAYER_LABEL, layerColumns } from "./layout";

const ModuleGraph = dynamic(() => import("./ModuleGraph"), {
  ssr: false,
  loading: () => <Skeleton className="h-[360px]" />,
});

const CATEGORY_LABEL: Record<string, string> = {
  LANGUAGE: "Languages",
  FRAMEWORK: "Frameworks",
  DATA: "Data",
  BUILD: "Build",
  TESTING: "Testing",
  RUNTIME: "Runtime",
  TOOLING: "Tooling",
};
const STAGE_LABEL: Record<string, string> = {
  EXTRACTING: "Extract",
  SCANNING: "Scan",
  ANALYZING: "Analyze",
  INDEXING: "Index",
  EMBEDDING: "Embed",
};
const STAGES_BY_JOB: Record<string, string[]> = {
  IMPORT_PIPELINE: ["Extract", "Scan", "Analyze", "Index"],
  REANALYZE: ["Analyze", "Index"],
  REINDEX: ["Index", "Embed"],
};
const BUSY = new Set(["IMPORTING", "ANALYZING", "INDEXING"]);

type AnalysisStatus = Schemas["AnalysisStatus"];

/**
 * S3 Project Overview (FR-040…FR-047; SCREEN_SPECIFICATION S3). Facts only, all from analysis:
 * technologies with evidence, languages, module graph / layers, where to start, structure, analysis
 * status with re-index, complexity indicators. Learning progress and the AI summary arrive with
 * their phases (P5, P6), so they aren't shown yet. Each panel renders on its own; while analysis
 * runs the header shows the stage stepper and panels show skeletons.
 */
export function OverviewPage({ projectId }: { projectId: string }) {
  const project = useProject(projectId);
  const overview = useOverview(projectId);
  const opened = useMarkOpened();
  const markOpened = opened.mutate;
  const [openModule, setOpenModule] = useState<ModuleNodeView | null>(null);
  const onOpen = useCallback((m: ModuleNodeView) => setOpenModule(m), []);

  useEffect(() => {
    markOpened(projectId);
  }, [projectId, markOpened]);

  const gone = [project.error, overview.error].some(
    (e) => e instanceof ApiError && e.code === "PROJECT_NOT_FOUND",
  );
  if (gone) {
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
  if (project.isError) {
    return (
      <ErrorState error={project.error} onRetry={() => void project.refetch()} className="m-6" />
    );
  }

  const p = project.data;
  const o = overview.data;
  const busy = o ? BUSY.has(o.status.projectStatus) : p ? BUSY.has(p.status) : false;
  const loadingFacts = !o || (busy && o.technologies.length === 0);
  return (
    <div className="mx-auto flex w-full max-w-[1400px] flex-col gap-4 px-4 py-6 sm:px-6">
      {p ? (
        <PageHeader
          title={p.name}
          description={<HeaderFacts project={p} status={o?.status} />}
          actions={
            <div className="flex flex-wrap gap-2">
              <Button asChild variant="secondary">
                <Link href={`/projects/${projectId}/code`}>Explore code</Link>
              </Button>
              <Button asChild variant="secondary">
                <Link href={`/projects/${projectId}/search`}>
                  <Search aria-hidden="true" /> Search
                </Link>
              </Button>
            </div>
          }
        />
      ) : (
        <Skeleton className="h-14" />
      )}
      <ProjectNav projectId={projectId} />
      {o?.status.activeJob ? <ActiveJob status={o.status} /> : null}
      {overview.isError ? (
        <ErrorState error={overview.error} onRetry={() => void overview.refetch()} />
      ) : null}

      {o && !busy ? <NarrativeCard projectId={projectId} /> : null}

      <div className="grid gap-4 lg:grid-cols-3">
        <Panel title="Technologies" loading={loadingFacts}>
          {o ? <Technologies projectId={projectId} technologies={o.technologies} /> : null}
        </Panel>
        <Panel title="Languages" loading={!p}>
          {p ? <Languages project={p} /> : null}
        </Panel>
        <Panel title="Analysis status" loading={!o}>
          {o ? <StatusPanel projectId={projectId} status={o.status} /> : null}
        </Panel>
      </div>

      <div className="grid gap-4 lg:grid-cols-3">
        <div className="lg:col-span-2">
          <ArchitecturePanel overview={o} loading={loadingFacts} onOpen={onOpen} />
        </div>
        <Panel title="Where to start" loading={loadingFacts}>
          {o ? <WhereToStart projectId={projectId} overview={o} /> : null}
        </Panel>
      </div>

      <div className="grid gap-4 lg:grid-cols-3">
        <div className="lg:col-span-2">
          <Panel title="Project structure" loading={loadingFacts}>
            {o ? <Structure overview={o} /> : null}
          </Panel>
        </div>
        <Panel title="Size & complexity" loading={loadingFacts}>
          {o ? <ComplexityPanel projectId={projectId} overview={o} /> : null}
        </Panel>
      </div>

      <ModuleFilesSheet
        projectId={projectId}
        module={openModule}
        onClose={() => setOpenModule(null)}
      />
    </div>
  );
}

function HeaderFacts({ project, status }: { project: ProjectDetail; status?: AnalysisStatus }) {
  const s = STATUS[status?.projectStatus ?? project.status];
  return (
    <span className="flex flex-wrap items-center gap-2">
      <StatusBadge kind={s.kind} label={s.label} />
      <span>
        {project.sourceType === "GITHUB" ? "GitHub" : "ZIP"}
        {project.source.ref ? ` · ${project.source.ref}` : ""}
        {project.source.commitSha ? ` @ ${project.source.commitSha.slice(0, 7)}` : ""} · imported{" "}
        {new Date(project.createdAt).toLocaleDateString()} · {formatBytes(project.sizeBytes)}
      </span>
    </span>
  );
}

function ActiveJob({ status }: { status: AnalysisStatus }) {
  const job = status.activeJob!;
  const stages = STAGES_BY_JOB[job.type] ?? ["Working"];
  return (
    <JobProgress
      title={job.type === "REINDEX" ? "Building semantic search" : "Analyzing project"}
      stages={stages}
      currentStage={job.stage ? (STAGE_LABEL[job.stage] ?? null) : null}
      status={job.status as JobProgressStatus}
      progress={job.progress}
      message={job.message}
      elapsedMs={job.elapsedMs}
      etaMs={job.etaMs}
    />
  );
}

function Panel({
  title,
  loading,
  actions,
  children,
}: {
  title: string;
  loading?: boolean;
  actions?: React.ReactNode;
  children?: React.ReactNode;
}) {
  const id = `panel-${title.toLowerCase().replace(/[^a-z]+/g, "-")}`;
  return (
    <section
      aria-labelledby={id}
      className="flex h-full flex-col gap-3 rounded-lg border border-border bg-surface-1 p-4"
    >
      <div className="flex items-center justify-between gap-2">
        <h2
          id={id}
          className="text-xs font-semibold tracking-wide text-foreground-secondary uppercase"
        >
          {title}
        </h2>
        {actions}
      </div>
      {loading ? (
        <div className="flex flex-col gap-2" aria-busy="true">
          <Skeleton className="h-4 w-3/4" />
          <Skeleton className="h-4 w-1/2" />
          <Skeleton className="h-4 w-2/3" />
        </div>
      ) : (
        children
      )}
    </section>
  );
}

function Technologies({
  projectId,
  technologies,
}: {
  projectId: string;
  technologies: TechnologyView[];
}) {
  if (technologies.length === 0) {
    return (
      <p className="text-sm text-foreground-secondary">
        No technologies detected from build files.
      </p>
    );
  }
  const groups = new Map<string, TechnologyView[]>();
  for (const t of technologies) groups.set(t.category, [...(groups.get(t.category) ?? []), t]);
  return (
    <dl className="grid grid-cols-[auto_1fr] gap-x-4 gap-y-2 text-sm">
      {[...groups.entries()].map(([category, list]) => (
        <div key={category} className="contents">
          <dt className="text-foreground-secondary">{CATEGORY_LABEL[category] ?? category}</dt>
          <dd className="flex flex-wrap gap-x-3 gap-y-1">
            {list.map((t) => (
              <Popover key={t.name}>
                <PopoverTrigger asChild>
                  <button
                    type="button"
                    className="underline decoration-dotted underline-offset-4 hover:text-primary"
                    aria-label={`${t.name}${t.version ? ` ${t.version}` : ""}: show evidence`}
                  >
                    {t.name}
                    {t.version ? (
                      <span className="text-foreground-secondary"> {t.version}</span>
                    ) : null}
                  </button>
                </PopoverTrigger>
                <PopoverContent className="w-80 text-sm">
                  <p className="mb-2 font-medium">
                    Evidence for {t.name} ({t.confidence === "HIGH" ? "high" : "medium"} confidence)
                  </p>
                  <ul className="space-y-1">
                    {t.evidence.map((e, i) => (
                      <li key={i}>
                        <Link
                          href={codeHref(projectId, {
                            path: e.path,
                            startLine: e.line ?? 1,
                            endLine: e.line ?? 1,
                          })}
                          className="font-mono text-xs text-primary underline underline-offset-2"
                        >
                          {e.path}
                          {e.line ? `:${e.line}` : ""}
                        </Link>
                        {e.detail ? (
                          <span className="block text-xs text-foreground-secondary">
                            {e.detail}
                          </span>
                        ) : null}
                      </li>
                    ))}
                  </ul>
                </PopoverContent>
              </Popover>
            ))}
          </dd>
        </div>
      ))}
    </dl>
  );
}

function Languages({ project }: { project: ProjectDetail }) {
  const total = project.languages.reduce((sum, l) => sum + l.loc, 0);
  if (project.languages.length === 0 || total === 0) {
    return <p className="text-sm text-foreground-secondary">No source languages detected.</p>;
  }
  return (
    <div className="flex flex-col gap-2 text-sm">
      <ul className="flex flex-col gap-1.5">
        {project.languages.slice(0, 6).map((l) => {
          const share = Math.round((100 * l.loc) / total);
          return (
            <li key={l.language} className="grid grid-cols-[6rem_1fr_3rem] items-center gap-2">
              <span className="truncate">{l.language}</span>
              <span className="h-2 overflow-hidden rounded bg-surface-2" aria-hidden="true">
                <span
                  className="block h-full rounded bg-primary"
                  style={{ width: `${Math.max(share, 2)}%` }}
                />
              </span>
              <span className="text-right text-foreground-secondary tabular-nums">{share}%</span>
            </li>
          );
        })}
      </ul>
      <p className="text-foreground-secondary">
        {project.counts.files.toLocaleString()} files · {total.toLocaleString()} lines of code
      </p>
    </div>
  );
}

function StatusPanel({ projectId, status }: { projectId: string; status: AnalysisStatus }) {
  const trigger = useTriggerAnalysis(projectId);
  const { analysis, index, diagnostics } = status;
  const embeddingIncomplete =
    !status.activeJob && index.state === "BUILDING" && index.chunksEmbedded < index.chunksTotal;
  const indexFailed = !status.activeJob && index.state === "FAILED";
  const partial = status.projectStatus === "PARTIAL";
  const running = Boolean(status.activeJob);
  const indexText =
    index.state === "READY"
      ? `Indexed (${index.embeddingModel ?? "embeddings"})`
      : index.state === "STALE"
        ? "Index built with a previous embedding model"
        : index.state === "BUILDING"
          ? `Semantic search ${Math.floor(index.semanticCoverage * 100)}% ready`
          : index.state === "FAILED"
            ? "Indexing failed"
            : "Not indexed yet";
  return (
    <div className="flex flex-col gap-3 text-sm">
      <ul className="space-y-1">
        <li>
          <StatusBadge
            kind={
              analysis.state === "DONE"
                ? "success"
                : analysis.state === "RUNNING"
                  ? "running"
                  : analysis.state === "FAILED"
                    ? "danger"
                    : "neutral"
            }
            label={
              analysis.state === "DONE"
                ? "Analyzed"
                : analysis.state === "RUNNING"
                  ? "Analyzing"
                  : analysis.state === "FAILED"
                    ? "Analysis failed"
                    : "Not analyzed"
            }
          />{" "}
          <span className="text-foreground-secondary">
            {analysis.files.parsed} parsed
            {analysis.files.partial ? ` · ${analysis.files.partial} partly` : ""}
            {analysis.files.failed ? ` · ${analysis.files.failed} failed` : ""}
          </span>
        </li>
        <li>
          <StatusBadge
            kind={
              index.state === "READY"
                ? "success"
                : index.state === "BUILDING" && running
                  ? "running"
                  : index.state === "NOT_STARTED"
                    ? "neutral"
                    : "warning"
            }
            label={indexText}
          />
        </li>
      </ul>
      <p className="text-foreground-secondary">
        {index.indexedFiles} indexed · {index.ignoredFiles} ignored ·{" "}
        <span className="inline-flex items-center gap-1">
          <ShieldAlert className="size-3.5" aria-hidden="true" />
          {index.sensitiveFiles} sensitive
        </span>{" "}
        · {diagnostics.errors + diagnostics.warnings} diagnostic
        {diagnostics.errors + diagnostics.warnings === 1 ? "" : "s"}
        {index.lastIndexedAt ? ` · indexed ${new Date(index.lastIndexedAt).toLocaleString()}` : ""}
      </p>
      {diagnostics.byCode.length > 0 ? (
        <p className="text-xs text-foreground-secondary">
          {diagnostics.byCode.map((c) => `${c.code} × ${c.count}`).join(" · ")}
        </p>
      ) : null}
      {embeddingIncomplete || indexFailed || partial ? (
        <p
          role="status"
          className="flex items-start gap-2 rounded-md border border-warning/40 bg-warning-subtle p-2"
        >
          <TriangleAlert className="mt-0.5 size-4 shrink-0 text-warning" aria-hidden="true" />
          Analysis complete. Semantic search is unavailable until indexing finishes.
        </p>
      ) : null}
      <div className="flex flex-wrap gap-2">
        <Button
          size="sm"
          variant={embeddingIncomplete || indexFailed || partial ? "default" : "outline"}
          disabled={running || trigger.isPending}
          onClick={() => trigger.mutate("INDEX_ONLY")}
        >
          {trigger.isPending && trigger.variables === "INDEX_ONLY" ? (
            <Loader2 className="size-3.5 animate-spin" aria-hidden="true" />
          ) : null}
          {embeddingIncomplete || indexFailed || partial ? "Resume indexing" : "Re-index"}
        </Button>
        <Button
          size="sm"
          variant="outline"
          disabled={running || trigger.isPending}
          onClick={() => trigger.mutate("ANALYSIS_AND_INDEX")}
        >
          Re-analyze
        </Button>
      </div>
      {trigger.isError ? (
        <p className="text-sm text-danger" role="alert">
          {(trigger.error as Error).message}
        </p>
      ) : null}
    </div>
  );
}

function ArchitecturePanel({
  overview,
  loading,
  onOpen,
}: {
  overview: OverviewView | undefined;
  loading: boolean;
  onOpen: (m: ModuleNodeView) => void;
}) {
  const [view, setView] = useState<"GRAPH" | "LAYERS">("GRAPH");
  const graph = overview?.modules;
  return (
    <Panel
      title="Architecture"
      loading={loading}
      actions={
        <div
          role="group"
          aria-label="Architecture view"
          className="inline-flex rounded-md border border-border p-0.5 text-xs"
        >
          {(["GRAPH", "LAYERS"] as const).map((v) => (
            <button
              key={v}
              type="button"
              aria-pressed={view === v}
              onClick={() => setView(v)}
              className={cn(
                "rounded px-2 py-0.5",
                view === v
                  ? "bg-surface-2 font-medium text-foreground"
                  : "text-foreground-secondary",
              )}
            >
              {v === "GRAPH" ? "Graph" : "Layers"}
            </button>
          ))}
        </div>
      }
    >
      {!graph || graph.nodes.length === 0 ? (
        <p className="text-sm text-foreground-secondary">
          No modules detected (no analyzable source files).
        </p>
      ) : view === "GRAPH" ? (
        <>
          <ModuleGraph graph={graph} onOpen={onOpen} />
          <p className="text-xs text-foreground-secondary">
            Arrows point from a module to the modules it uses; numbers count the dependencies.
            Select a module to see its files.
          </p>
        </>
      ) : (
        <div className="flex gap-3 overflow-x-auto pb-1">
          {layerColumns(graph.nodes).map((column) => (
            <div key={column.layer} className="min-w-40 flex-1">
              <h3 className="mb-2 text-xs font-medium text-foreground-secondary">
                {LAYER_LABEL[column.layer] ?? column.layer}
              </h3>
              <ul className="flex flex-col gap-2">
                {column.nodes.map((m) => (
                  <li key={m.id}>
                    <button
                      type="button"
                      onClick={() => onOpen(m)}
                      className="w-full rounded-md border border-border-strong bg-surface-1 px-2 py-1.5 text-left text-xs hover:border-primary"
                    >
                      <span className="block truncate font-medium">{m.label}</span>{" "}
                      <span className="text-foreground-secondary">
                        {m.fileCount} files · used by {m.fanIn} · uses {m.fanOut}
                      </span>
                      <span className="sr-only">. Show files</span>
                    </button>
                  </li>
                ))}
              </ul>
            </div>
          ))}
        </div>
      )}
    </Panel>
  );
}

function ModuleFilesSheet({
  projectId,
  module,
  onClose,
}: {
  projectId: string;
  module: ModuleNodeView | null;
  onClose: () => void;
}) {
  const files = useModuleFiles(projectId, module?.id ?? null);
  return (
    <Sheet open={module !== null} onOpenChange={(open) => (!open ? onClose() : undefined)}>
      <SheetContent side="right" className="w-full sm:max-w-md">
        <SheetHeader>
          <SheetTitle>{module?.label ?? "Module"}</SheetTitle>
          <SheetDescription>
            {module ? `${LAYER_LABEL[module.layer] ?? module.layer} · ${module.key}` : ""}
          </SheetDescription>
        </SheetHeader>
        <div className="overflow-auto px-4 pb-4">
          {files.isPending ? (
            <Skeleton className="h-24" />
          ) : files.isError ? (
            <ErrorState error={files.error} onRetry={() => void files.refetch()} />
          ) : (
            <ul className="flex flex-col gap-1 text-sm">
              {files.data.map((f) => (
                <li key={f.fileId}>
                  <Link
                    href={`/projects/${projectId}/code?path=${encodeURIComponent(f.path)}`}
                    className="font-mono text-xs text-primary underline underline-offset-2"
                  >
                    {f.path.split("/").pop()}
                  </Link>
                  <span className="ml-2 text-xs text-foreground-secondary">
                    {f.loc ?? 0} lines
                    {f.role && f.role !== "SOURCE" ? ` · ${f.role.toLowerCase()}` : ""}
                  </span>
                </li>
              ))}
            </ul>
          )}
        </div>
      </SheetContent>
    </Sheet>
  );
}

function WhereToStart({ projectId, overview }: { projectId: string; overview: OverviewView }) {
  const [showRoutes, setShowRoutes] = useState(false);
  return (
    <div className="flex flex-col gap-3 text-sm">
      <div>
        <h3 className="text-xs font-medium text-foreground-secondary">Entry points</h3>
        {overview.entryPoints.length === 0 ? (
          <p className="text-foreground-secondary">None detected.</p>
        ) : (
          <ul className="mt-1 space-y-1">
            {overview.entryPoints.map((e, i) => (
              <li key={i}>
                <Link
                  href={codeHref(projectId, {
                    path: e.path,
                    startLine: e.symbol?.startLine ?? 1,
                    endLine: e.symbol?.endLine ?? 1,
                  })}
                  className="text-primary underline underline-offset-2"
                >
                  {entryName(e)}
                </Link>{" "}
                <span className="text-xs text-foreground-secondary">{entryKind(e)}</span>
              </li>
            ))}
          </ul>
        )}
      </div>
      <div>
        <h3 className="text-xs font-medium text-foreground-secondary">HTTP routes</h3>
        {overview.routesCount === 0 ? (
          <p className="text-foreground-secondary">None detected.</p>
        ) : (
          <>
            <button
              type="button"
              aria-expanded={showRoutes}
              onClick={() => setShowRoutes((s) => !s)}
              className="mt-1 text-primary underline underline-offset-2"
            >
              {overview.routesCount} route{overview.routesCount === 1 ? "" : "s"}
            </button>
            {showRoutes ? (
              <ul className="mt-1 space-y-0.5 font-mono text-xs">
                {overview.routes.map((r, i) => (
                  <li key={i}>
                    <Link
                      href={codeHref(projectId, {
                        path: r.filePath,
                        startLine: r.line ?? 1,
                        endLine: r.line ?? 1,
                      })}
                      className="hover:underline"
                    >
                      <span className="font-semibold">{r.httpMethod ?? "ANY"}</span> {r.path}
                    </Link>
                  </li>
                ))}
                {overview.routesCount > overview.routes.length ? (
                  <li className="text-foreground-secondary">
                    and {overview.routesCount - overview.routes.length} more
                  </li>
                ) : null}
              </ul>
            ) : null}
          </>
        )}
      </div>
      <div>
        <h3 className="text-xs font-medium text-foreground-secondary">Key components</h3>
        {overview.keyComponents.length === 0 ? (
          <p className="text-foreground-secondary">None detected.</p>
        ) : (
          <ul className="mt-1 space-y-1">
            {overview.keyComponents.map((k) => (
              <li key={k.symbol.id}>
                <Link
                  href={codeHref(projectId, {
                    path: k.symbol.path,
                    startLine: k.symbol.startLine,
                    endLine: k.symbol.endLine,
                  })}
                  className="text-primary underline underline-offset-2"
                >
                  {k.symbol.name}
                </Link>{" "}
                <span className="text-xs text-foreground-secondary">
                  used by {k.value} file{k.value === 1 ? "" : "s"}
                </span>
              </li>
            ))}
          </ul>
        )}
      </div>
    </div>
  );
}

type EntryPoint = OverviewView["entryPoints"][number];

/** What to call an entry point: its symbol, an npm script, or the file. */
export function entryName(e: EntryPoint): string {
  if (e.kind === "PACKAGE_JSON_SCRIPT" && typeof e.detail.name === "string")
    return `npm run ${e.detail.name}`;
  if (e.symbol)
    return e.symbol.kind === "METHOD"
      ? `${e.symbol.qualifiedName.split(/[.#]/).slice(-2, -1)[0]}.${e.symbol.name}`
      : e.symbol.name;
  return e.path.split("/").pop() ?? e.path;
}

const ENTRY_KIND: Record<string, string> = {
  SPRING_BOOT_APP: "Spring Boot app",
  MAIN_METHOD: "main method",
  NEXT_ROUTE: "Next.js route",
  SERVER_BOOTSTRAP: "starts the server",
  NEST_BOOTSTRAP: "NestJS bootstrap",
  PACKAGE_JSON_MAIN: "package main",
  PACKAGE_JSON_BIN: "command-line tool",
  PACKAGE_JSON_SCRIPT: "npm script",
};

export function entryKind(e: EntryPoint): string {
  const label = ENTRY_KIND[e.kind] ?? e.kind.toLowerCase().replaceAll("_", " ");
  return e.kind === "NEXT_ROUTE" && typeof e.detail.route === "string"
    ? `${label} ${e.detail.route}`
    : label;
}

function Structure({ overview }: { overview: OverviewView }) {
  if (overview.structure.length === 0)
    return <p className="text-sm text-foreground-secondary">No files.</p>;
  return (
    <table className="w-full text-sm">
      <thead className="sr-only">
        <tr>
          <th>Path</th>
          <th>Role</th>
          <th>Files</th>
          <th>Languages</th>
        </tr>
      </thead>
      <tbody>
        {overview.structure.map((e) => (
          <tr key={e.path} className="border-b border-border last:border-0">
            <td className="py-1.5 pr-3 font-mono text-xs">
              {e.path}
              {e.directory ? "/" : ""}
            </td>
            <td className="py-1.5 pr-3 text-foreground-secondary">
              {e.role ? e.role.toLowerCase() : "—"}
            </td>
            <td className="py-1.5 pr-3 text-foreground-secondary tabular-nums">
              {e.files} file{e.files === 1 ? "" : "s"}
              {e.ignoredFiles ? ` · ${e.ignoredFiles} ignored` : ""}
            </td>
            <td className="py-1.5 text-foreground-secondary">{e.languages.join(", ")}</td>
          </tr>
        ))}
      </tbody>
    </table>
  );
}

function ComplexityPanel({ projectId, overview }: { projectId: string; overview: OverviewView }) {
  const c = overview.complexity;
  return (
    <details className="text-sm">
      <summary className="cursor-pointer text-foreground-secondary">
        Indicators, not quality scores
      </summary>
      <div className="mt-2 flex flex-col gap-3">
        <Metric title="Largest files">
          {c.largestFiles.map((f) => (
            <li key={f.fileId}>
              <Link
                href={`/projects/${projectId}/code?path=${encodeURIComponent(f.path)}`}
                className="hover:underline"
              >
                {f.path.split("/").pop()}
              </Link>{" "}
              <span className="text-foreground-secondary">{f.loc} lines</span>
            </li>
          ))}
        </Metric>
        <Metric title="Longest methods">
          {c.longestMethods.map((m) => (
            <li key={m.symbol.id}>
              <Link
                href={codeHref(projectId, {
                  path: m.symbol.path,
                  startLine: m.symbol.startLine,
                  endLine: m.symbol.endLine,
                })}
                className="hover:underline"
              >
                {m.symbol.qualifiedName.split(".").pop()}
              </Link>{" "}
              <span className="text-foreground-secondary">{m.value} lines</span>
            </li>
          ))}
        </Metric>
        <Metric title="Most branching">
          {c.mostComplexMethods.map((m) => (
            <li key={m.symbol.id}>
              {m.symbol.qualifiedName.split(".").pop()}{" "}
              <span className="text-foreground-secondary">complexity {m.value}</span>
            </li>
          ))}
        </Metric>
      </div>
    </details>
  );
}

function Metric({ title, children }: { title: string; children: React.ReactNode }) {
  return (
    <div>
      <h3 className="text-xs font-medium text-foreground-secondary">{title}</h3>
      <ul className="mt-1 space-y-0.5 font-mono text-xs">{children}</ul>
    </div>
  );
}
