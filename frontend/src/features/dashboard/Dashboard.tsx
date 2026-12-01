"use client";

import { ArrowRight, Cpu, Database, FolderLock, Globe, Plus, ShieldCheck, Tag } from "lucide-react";
import Link from "next/link";
import { useSyncExternalStore, type ReactNode } from "react";
import { PageHeader } from "@/components/common/PageHeader";
import { QueryState } from "@/components/common/QueryState";
import { StatusBadge } from "@/components/common/StatusBadge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Skeleton } from "@/components/ui/skeleton";
import { AiStatusDetails } from "@/features/ai/AiStatusPill";
import { useAiAvailability } from "@/features/ai/useAiAvailability";
import { NoProjects, STATUS } from "@/features/projects/ProjectsPage";
import { useProjects } from "@/features/projects/api";
import { formatWhen, topicHref, useDashboard, type DashboardView } from "@/features/progress/api";
import { useSystemInfo, type SystemInfo } from "@/features/system/useSystemInfo";

/** Time-aware greeting. The server renders "Welcome"; the client renders the local-time greeting. */
function useGreeting(): string {
  return useSyncExternalStore(
    subscribeNever,
    () => {
      const hour = new Date().getHours();
      return hour < 12 ? "Good morning" : hour < 18 ? "Good afternoon" : "Good evening";
    },
    () => "Welcome",
  );
}

const subscribeNever = () => () => {};

/**
 * Dashboard (SCREEN_SPECIFICATION.md S1): continue learning and what to do next, AI status and
 * topic progress, recent projects, recent activity. Installation facts and privacy share one card.
 */
export function Dashboard() {
  const greeting = useGreeting();
  const systemInfo = useSystemInfo();
  const dashboard = useDashboard();

  return (
    <div className="mx-auto w-full max-w-[1400px] space-y-6 px-4 py-6 sm:px-8">
      <PageHeader
        title={greeting}
        description="Pick up where you left off. CodeMentor turns your own projects into lessons, entirely on this computer."
        actions={
          <Button asChild>
            <Link href="/import">
              <Plus aria-hidden="true" />
              Import project
            </Link>
          </Button>
        }
      />

      <div className="grid gap-4 lg:grid-cols-3">
        <div className="space-y-4 lg:col-span-2">
          <Card className="border-primary/30 bg-linear-to-br from-primary-subtle to-transparent">
            <CardHeader>
              <CardTitle>Continue learning</CardTitle>
            </CardHeader>
            <CardContent>
              <QueryState
                query={dashboard}
                loading={<FactsSkeleton rows={2} />}
                errorTitle="Couldn't load your learning"
              >
                {(d) => <ContinueLearningItem item={d.continueLearning} />}
              </QueryState>
            </CardContent>
          </Card>
          <Card>
            <CardHeader>
              <CardTitle>Recommended next</CardTitle>
              <CardDescription>Chosen from your path and your quiz answers.</CardDescription>
            </CardHeader>
            <CardContent>
              <QueryState
                query={dashboard}
                loading={<FactsSkeleton rows={3} />}
                errorTitle="Couldn't load recommendations"
              >
                {(d) => <Recommendations items={d.recommendations} />}
              </QueryState>
            </CardContent>
          </Card>
          <RecentProjects />
        </div>

        <div className="space-y-4">
          <AiStatusCard />
          <Card>
            <CardHeader>
              <CardTitle>Learning progress</CardTitle>
              <CardDescription>Topics completed per project.</CardDescription>
            </CardHeader>
            <CardContent>
              <QueryState
                query={dashboard}
                loading={<FactsSkeleton rows={2} />}
                errorTitle="Couldn't load progress"
              >
                {(d) => <ProjectProgressList rows={d.progress} />}
              </QueryState>
            </CardContent>
          </Card>
        </div>
      </div>

      <Card>
        <CardHeader>
          <CardTitle>Recent activity</CardTitle>
        </CardHeader>
        <CardContent>
          <QueryState
            query={dashboard}
            loading={<FactsSkeleton rows={3} />}
            errorTitle="Couldn't load recent activity"
          >
            {(d) => <RecentActivity items={d.recentActivity} />}
          </QueryState>
        </CardContent>
      </Card>

      <Card>
        <CardHeader>
          <CardTitle>This installation</CardTitle>
          <CardDescription>
            Live facts reported by the CodeMentor backend, and where your data goes.
          </CardDescription>
        </CardHeader>
        <CardContent className="grid gap-6 md:grid-cols-2">
          <QueryState
            query={systemInfo}
            errorTitle="Couldn't load installation details"
            loading={<FactsSkeleton />}
          >
            {(info) => (
              <>
                <InstallationFacts info={info} />
                <PrivacyFacts info={info} />
              </>
            )}
          </QueryState>
        </CardContent>
      </Card>
    </div>
  );
}

/** S1 › Continue learning: one item, never a carousel. */
function ContinueLearningItem({ item }: { item: DashboardView["continueLearning"] }) {
  if (!item) {
    return (
      <p className="text-sm text-foreground-secondary">
        Import a project and generate a learning path to start learning.
      </p>
    );
  }
  if (item.reason === "NO_PATH" || !item.topicId) {
    return (
      <div className="flex flex-wrap items-center justify-between gap-3 text-sm">
        <p>
          No learning path yet for <span className="font-medium">{item.projectName}</span>.
        </p>
        <Button asChild>
          <Link href={`/projects/${item.projectId}/learn`}>
            Generate a learning path for {item.projectName}
          </Link>
        </Button>
      </div>
    );
  }
  const verb = item.reason === "IN_PROGRESS" ? "Continue" : "Start";
  return (
    <div className="flex flex-wrap items-center justify-between gap-3 text-sm">
      <div className="min-w-0">
        <p className="text-foreground-secondary">
          {item.projectName}
          {item.moduleTitle ? ` · ${item.moduleTitle}` : ""}
        </p>
        <p className="font-medium text-foreground">{item.topicTitle}</p>
        <p className="text-foreground-secondary">
          {item.reason === "IN_PROGRESS" ? "In progress" : "Next in your path"}
        </p>
      </div>
      <Button asChild>
        <Link
          href={topicHref(item.projectId, item.topicId)}
          aria-label={`${verb}: ${item.topicTitle}`}
        >
          {verb}
          <ArrowRight aria-hidden="true" />
        </Link>
      </Button>
    </div>
  );
}

/** S1 › Recommended next: up to 3 items across projects, each with its reason. */
function Recommendations({ items }: { items: DashboardView["recommendations"] }) {
  if (items.length === 0) {
    return (
      <p className="text-sm text-foreground-secondary">
        Recommendations appear once you have a learning path.
      </p>
    );
  }
  return (
    <ul className="space-y-2">
      {items.map(({ projectId, projectName, recommendation: r }) => (
        <li key={`${projectId}-${r.topicId}`} className="text-sm">
          <Link
            href={topicHref(projectId, r.topicId)}
            className="group flex items-center gap-3 rounded-lg border border-border bg-surface-2/50 px-3 py-2.5 transition-colors hover:border-border-strong hover:bg-surface-2"
          >
            <span className="min-w-0 flex-1">
              <span className="font-medium text-foreground group-hover:underline">{r.title}</span>{" "}
              <span className="text-foreground-secondary">({projectName})</span>
              <span className="block text-foreground-secondary">{r.reasonText}</span>
            </span>
            <ArrowRight
              aria-hidden="true"
              className="size-4 shrink-0 text-foreground-muted group-hover:text-primary"
            />
          </Link>
        </li>
      ))}
    </ul>
  );
}

/** S1 › Learning progress: countable topics only, never knowledge percentages. */
function ProjectProgressList({ rows }: { rows: DashboardView["progress"] }) {
  if (rows.length === 0) {
    return <p className="text-sm text-foreground-secondary">No learning paths yet.</p>;
  }
  return (
    <ul className="space-y-3 text-sm">
      {rows.map((p) => {
        const label = `${p.projectName}: ${p.completed} of ${p.total} topics completed`;
        return (
          <li key={p.projectId}>
            <div className="flex justify-between gap-2">
              <Link href={`/projects/${p.projectId}/learn`} className="font-medium hover:underline">
                {p.projectName}
              </Link>
              <span className="text-foreground-secondary">
                {p.completed}/{p.total}
              </span>
            </div>
            <div
              role="progressbar"
              aria-label={label}
              aria-valuemin={0}
              aria-valuemax={p.total}
              aria-valuenow={p.completed}
              className="mt-1 h-1.5 overflow-hidden rounded-full bg-muted"
            >
              <div
                className="h-full rounded-full bg-primary"
                style={{ width: `${p.total === 0 ? 0 : (100 * p.completed) / p.total}%` }}
              />
            </div>
          </li>
        );
      })}
    </ul>
  );
}

/** S1 › Recent activity: the last 8 history entries across projects. */
function RecentActivity({ items }: { items: DashboardView["recentActivity"] }) {
  if (items.length === 0) {
    return <p className="text-sm text-foreground-secondary">No learning activity yet.</p>;
  }
  return (
    <ul className="divide-y divide-border text-sm">
      {items.map(({ projectId, projectName, entry }) => (
        <li key={entry.id} className="flex flex-wrap gap-x-3 py-2 first:pt-0 last:pb-0">
          <time
            dateTime={entry.createdAt}
            className="w-16 shrink-0 whitespace-nowrap text-foreground-secondary"
          >
            {formatWhen(entry.createdAt)}
          </time>
          <span className="min-w-0 flex-1">
            {entry.topicId ? (
              <Link href={topicHref(projectId, entry.topicId)} className="hover:underline">
                {entry.title}
              </Link>
            ) : (
              entry.title
            )}
          </span>
          <span className="text-foreground-secondary">{projectName}</span>
        </li>
      ))}
    </ul>
  );
}

/** S1 › Recent projects (E1 when there are none). */
function RecentProjects() {
  const projects = useProjects("lastOpenedAt,desc", 5);
  return (
    <Card>
      <CardHeader className="flex flex-row items-center justify-between space-y-0">
        <CardTitle>Recent projects</CardTitle>
        <Link href="/projects" className="text-sm text-primary hover:underline">
          View all
        </Link>
      </CardHeader>
      <CardContent>
        <QueryState
          query={projects}
          loading={<FactsSkeleton rows={2} />}
          errorTitle="Couldn't load projects"
          isEmpty={(d) => d.items.length === 0}
          empty={<NoProjects />}
        >
          {(page) => (
            <ul className="divide-y divide-border">
              {page.items.map((p) => (
                <li
                  key={p.id}
                  className="flex flex-wrap items-center gap-3 py-2 text-sm first:pt-0 last:pb-0"
                >
                  {p.status === "READY" || p.status === "PARTIAL" ? (
                    <Link href={`/projects/${p.id}`} className="font-medium hover:underline">
                      {p.name}
                    </Link>
                  ) : (
                    <span className="font-medium">{p.name}</span>
                  )}
                  <span className="text-foreground-secondary">{p.primaryLanguages.join(", ")}</span>
                  <StatusBadge kind={STATUS[p.status].kind} label={STATUS[p.status].label} />
                </li>
              ))}
            </ul>
          )}
        </QueryState>
      </CardContent>
    </Card>
  );
}

/** S1 › AI status: compact summary with actions (degraded/unavailable → what to do). */
function AiStatusCard() {
  const { state, status } = useAiAvailability();
  return (
    <Card>
      <CardHeader>
        <CardTitle>AI status</CardTitle>
        <CardDescription>Local models through Ollama.</CardDescription>
      </CardHeader>
      <CardContent className="text-sm">
        <AiStatusDetails state={state} status={status} />
      </CardContent>
    </Card>
  );
}

function InstallationFacts({ info }: { info: SystemInfo }) {
  return (
    <dl className="divide-y divide-border">
      <Fact icon={Tag} label="Version">
        {info.version}
      </Fact>
      <Fact icon={Database} label="Database">
        PostgreSQL {info.postgresVersion}
      </Fact>
      <Fact icon={Cpu} label="Vector search">
        {info.pgvectorVersion ? (
          <span className="inline-flex items-center gap-2">
            pgvector {info.pgvectorVersion} <StatusBadge kind="success" label="Ready" />
          </span>
        ) : (
          <StatusBadge kind="danger" label="Not installed" />
        )}
      </Fact>
      <Fact icon={FolderLock} label="Data directory">
        <code className="text-sm break-all">{info.dataDir}</code>
      </Fact>
    </dl>
  );
}

function PrivacyFacts({ info }: { info: SystemInfo }) {
  const destinations = info.networkDestinations ?? [];
  return (
    <ul className="space-y-3">
      <li className="flex gap-2">
        <ShieldCheck className="mt-0.5 size-4 shrink-0 text-success" aria-hidden="true" />
        <span>
          {info.telemetry ? "Telemetry is enabled." : "No telemetry or analytics are collected."}
        </span>
      </li>
      <li className="flex gap-2">
        <FolderLock className="mt-0.5 size-4 shrink-0 text-success" aria-hidden="true" />
        <span>
          Your code and learning data are stored only in the data directory on this computer.
        </span>
      </li>
      <li className="flex gap-2">
        <Globe className="mt-0.5 size-4 shrink-0 text-foreground-secondary" aria-hidden="true" />
        {destinations.length === 0 ? (
          <span>This build makes no outbound network connections.</span>
        ) : (
          <span>
            Network destinations: {destinations.map((d) => `${d.host} (${d.purpose})`).join(", ")}
          </span>
        )}
      </li>
    </ul>
  );
}

function Fact({
  icon: Icon,
  label,
  children,
}: {
  icon: typeof Tag;
  label: string;
  children: ReactNode;
}) {
  return (
    <div className="grid grid-cols-[auto_8rem_1fr] items-start gap-3 py-2.5 first:pt-0 last:pb-0">
      <Icon className="mt-0.5 size-4 text-foreground-muted" aria-hidden="true" />
      <dt className="text-foreground-secondary">{label}</dt>
      <dd className="min-w-0 text-foreground">{children}</dd>
    </div>
  );
}

function FactsSkeleton({ rows = 4 }: { rows?: number }) {
  return (
    <div className="space-y-3" role="status" aria-busy="true" aria-label="Loading">
      {Array.from({ length: rows }, (_, i) => (
        <Skeleton key={i} className="h-5 w-full" />
      ))}
    </div>
  );
}
