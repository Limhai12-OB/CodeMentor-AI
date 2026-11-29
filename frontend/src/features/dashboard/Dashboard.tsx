"use client";

import { Cpu, Database, FolderLock, Globe, Plus, ShieldCheck, Tag } from "lucide-react";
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
 * Dashboard foundation (SCREEN_SPECIFICATION.md S1). Phase 1 shows real installation facts from
 * the backend; learning widgets (continue learning, recommendations, recent projects) are added by
 * the phases that produce their data, never with placeholder content.
 */
export function Dashboard() {
  const greeting = useGreeting();
  const systemInfo = useSystemInfo();

  return (
    <div className="mx-auto w-full max-w-[1200px] space-y-6 px-4 py-6 sm:px-6">
      <PageHeader
        title={greeting}
        description="CodeMentor turns your own projects into lessons and explanations, entirely on this computer."
        actions={
          <Button asChild>
            <Link href="/import">
              <Plus aria-hidden="true" />
              Import project
            </Link>
          </Button>
        }
      />

      <RecentProjects />

      <div className="grid gap-4 lg:grid-cols-3">
        <Card className="lg:col-span-2">
          <CardHeader>
            <CardTitle>This installation</CardTitle>
            <CardDescription>Live facts reported by the CodeMentor backend.</CardDescription>
          </CardHeader>
          <CardContent>
            <QueryState
              query={systemInfo}
              errorTitle="Couldn't load installation details"
              loading={<FactsSkeleton />}
            >
              {(info) => <InstallationFacts info={info} />}
            </QueryState>
          </CardContent>
        </Card>

        <div className="space-y-4">
          <AiStatusCard />
          <Card>
            <CardHeader>
              <CardTitle>Privacy</CardTitle>
              <CardDescription>Where your data goes.</CardDescription>
            </CardHeader>
            <CardContent>
              <QueryState
                query={systemInfo}
                loading={<FactsSkeleton rows={3} />}
                errorTitle="Privacy facts unavailable"
              >
                {(info) => <PrivacyFacts info={info} />}
              </QueryState>
            </CardContent>
          </Card>
        </div>
      </div>
    </div>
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
                    <Link href={`/projects/${p.id}/files`} className="font-medium hover:underline">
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
