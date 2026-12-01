"use client";

import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { Database, FolderLock, Globe, HardDrive, KeyRound, ShieldCheck } from "lucide-react";
import { useState, type ReactNode } from "react";
import { ConfirmDialog } from "@/components/common/ConfirmDialog";
import { CopyCommand } from "@/components/common/CopyCommand";
import { PageHeader } from "@/components/common/PageHeader";
import { QueryState } from "@/components/common/QueryState";
import { StatusBadge } from "@/components/common/StatusBadge";
import { Button } from "@/components/ui/button";
import { Card, CardContent } from "@/components/ui/card";
import { Skeleton } from "@/components/ui/skeleton";
import { useProjects } from "@/features/projects/api";
import { useSystemInfo, type SystemInfo } from "@/features/system/useSystemInfo";
import { api, unwrap } from "@/lib/api/client";
import { formatBytes } from "@/lib/format";

/**
 * Settings › Privacy & data (SCREEN_SPECIFICATION.md S9a, FR-140). Every statement comes from the
 * backend's live facts (`GET /system/info`), including the network destinations it actually uses.
 */
export function PrivacySettings() {
  const info = useSystemInfo();
  return (
    <div className="space-y-4">
      <PageHeader title="Privacy & data" description="Where your data lives and where it goes." />
      <QueryState
        query={info}
        loading={<Skeleton className="h-64 w-full" />}
        errorTitle="Couldn't load privacy facts"
      >
        {(data) => <PrivacyFacts info={data} />}
      </QueryState>
      <Card>
        <CardContent className="divide-y divide-border">
          <ProjectSizes />
          <Caches />
        </CardContent>
      </Card>
    </div>
  );
}

/** S9a › per-project data size (files, analysis, index and learning data on disk). */
function ProjectSizes() {
  const projects = useProjects("name,asc", 100);
  return (
    <Statement icon={HardDrive} title="Data per project">
      <QueryState
        query={projects}
        loading={<Skeleton className="h-5 w-48" />}
        errorTitle="Couldn't load projects"
      >
        {(page) =>
          page.items.length === 0 ? (
            <p>No projects yet.</p>
          ) : (
            <ul className="space-y-1">
              {page.items.map((p) => (
                <li key={p.id} className="flex justify-between gap-3">
                  <span className="truncate text-foreground">{p.name}</span>
                  <span>{formatBytes(p.diskUsageBytes)}</span>
                </li>
              ))}
            </ul>
          )
        }
      </QueryState>
      <p className="mt-2">Delete a project in My Projects to remove all of its data.</p>
    </Statement>
  );
}

/** S9a › reuse caches with a confirmed clear (FR-140). */
function Caches() {
  const client = useQueryClient();
  const [open, setOpen] = useState(false);
  const usage = useQuery({
    queryKey: ["system", "caches"],
    queryFn: ({ signal }) => unwrap(api.GET("/api/v1/system/caches", { signal })),
  });
  const clear = useMutation({
    mutationFn: () => unwrap(api.POST("/api/v1/system/caches/clear", { body: { confirm: true } })),
    onSuccess: (data) => client.setQueryData(["system", "caches"], data),
  });
  return (
    <Statement icon={Database} title="Caches">
      <QueryState
        query={usage}
        loading={<Skeleton className="h-5 w-48" />}
        errorTitle="Couldn't load cache sizes"
      >
        {(u) => (
          <p>
            Embeddings: {u.embeddingEntries} ({formatBytes(u.embeddingBytes)}) · Analysis results:{" "}
            {u.analysisEntries} ({formatBytes(u.analysisBytes)}). They let re-imports and
            re-indexing skip work already done.
          </p>
        )}
      </QueryState>
      <div className="mt-2 flex items-center gap-3">
        <Button
          size="sm"
          variant="outline"
          onClick={() => setOpen(true)}
          disabled={clear.isPending}
        >
          Clear caches…
        </Button>
        {clear.isSuccess ? <span role="status">Caches cleared.</span> : null}
        {clear.isError ? <span role="alert">Couldn&apos;t clear the caches.</span> : null}
      </div>
      <ConfirmDialog
        open={open}
        onOpenChange={setOpen}
        title="Clear caches?"
        description="Your projects and their search indexes stay. The next import or re-index recomputes what it needs, so it may take longer."
        confirmLabel="Clear caches"
        onConfirm={() => {
          setOpen(false);
          clear.mutate();
        }}
      />
    </Statement>
  );
}

function PrivacyFacts({ info }: { info: SystemInfo }) {
  const destinations = info.networkDestinations ?? [];
  return (
    <Card>
      <CardContent className="divide-y divide-border">
        <Statement icon={FolderLock} title="Stored on this computer">
          <p>Imported projects, analysis results and learning progress are kept in:</p>
          <CopyCommand command={info.dataDir ?? ""} className="mt-2 max-w-xl" />
          <p className="mt-2">
            Database: <code className="break-all">{info.databaseUrlRedacted}</code>
          </p>
        </Statement>
        <Statement icon={ShieldCheck} title="No telemetry">
          <p>
            {info.telemetry
              ? "Telemetry is enabled."
              : "CodeMentor collects no telemetry, analytics or crash reports."}
          </p>
        </Statement>
        <Statement icon={Globe} title="Network connections">
          {destinations.length === 0 ? (
            <p>This build makes no outbound network connections.</p>
          ) : (
            <ul className="space-y-2">
              {destinations.map((d) => (
                <li key={d.host + d.purpose} className="flex flex-wrap items-center gap-2">
                  <code>{d.host}</code>
                  <StatusBadge
                    kind={d.local ? "success" : "warning"}
                    label={d.local ? "this computer" : "another computer"}
                  />
                  <span className="text-foreground-secondary">
                    {d.purpose} · {d.when}
                  </span>
                </li>
              ))}
            </ul>
          )}
        </Statement>
        <Statement icon={KeyRound} title="Secrets in your code">
          <p>
            When projects are imported, files that look like secrets (for example <code>.env</code>,
            private keys, credential files) are detected on a best-effort basis, hidden in the code
            viewer and never sent to the AI. Detection can miss unusual formats, so avoid importing
            code that contains real credentials.
          </p>
        </Statement>
        <Statement icon={HardDrive} title="Protect the data directory">
          <p>
            CodeMentor doesn&apos;t encrypt its data. Turn on full-disk encryption (FileVault on
            macOS, BitLocker on Windows, LUKS on Linux) to protect it if your computer is lost.
          </p>
        </Statement>
      </CardContent>
    </Card>
  );
}

function Statement({
  icon: Icon,
  title,
  children,
}: {
  icon: typeof Globe;
  title: string;
  children: ReactNode;
}) {
  return (
    <section className="flex gap-3 py-4 text-sm first:pt-0 last:pb-0">
      <Icon className="mt-0.5 size-4 shrink-0 text-foreground-muted" aria-hidden="true" />
      <div className="min-w-0 flex-1">
        <h2 className="mb-1 font-medium text-foreground">{title}</h2>
        <div className="text-foreground-secondary">{children}</div>
      </div>
    </section>
  );
}
