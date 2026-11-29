"use client";

import { FolderLock, Globe, HardDrive, KeyRound, ShieldCheck } from "lucide-react";
import type { ReactNode } from "react";
import { CopyCommand } from "@/components/common/CopyCommand";
import { PageHeader } from "@/components/common/PageHeader";
import { QueryState } from "@/components/common/QueryState";
import { StatusBadge } from "@/components/common/StatusBadge";
import { Card, CardContent } from "@/components/ui/card";
import { Skeleton } from "@/components/ui/skeleton";
import { useSystemInfo, type SystemInfo } from "@/features/system/useSystemInfo";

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
    </div>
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
