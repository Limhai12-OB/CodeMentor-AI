"use client";

import { CopyCommand } from "@/components/common/CopyCommand";
import { StatusBadge, type StatusKind } from "@/components/common/StatusBadge";
import { Button } from "@/components/ui/button";
import { formatMs } from "@/lib/format";
import { useHealthCheck, useRouting, type HealthReport } from "@/features/ai/api";
import { SettingsSection } from "./SettingsSection";

const OVERALL: Record<HealthReport["overall"], { kind: StatusKind; label: string }> = {
  PASS: { kind: "success", label: "PASS" },
  WARN: { kind: "warning", label: "WARN" },
  FAIL: { kind: "danger", label: "FAIL" },
};

/**
 * S9 › Health check (FR-135): probes Ollama and each assigned model one at a time; models loaded
 * only for the probe are unloaded afterwards.
 */
export function HealthSection() {
  const health = useHealthCheck();
  const routing = useRouting();
  const report = health.data;

  return (
    <SettingsSection
      id="health"
      title="Health check"
      description="Runs a tiny request on each assigned model, one at a time, and unloads probed models afterwards."
      actions={
        <Button size="sm" loading={health.isPending} onClick={() => health.mutate()}>
          Run health check
        </Button>
      }
    >
      <div aria-live="polite" aria-busy={health.isPending}>
        {health.isPending ? (
          <ul className="space-y-1 text-sm">
            {(routing.data?.routes ?? []).map((r) => (
              <li key={r.taskType} className="flex items-center gap-3">
                <StatusBadge kind="running" label="Checking" />
                <span>{r.label}</span>
                <span className="font-mono text-xs text-foreground-secondary">{r.model}</span>
              </li>
            ))}
          </ul>
        ) : health.isError ? (
          <p role="alert" className="text-sm text-danger">
            {health.error.message}
          </p>
        ) : report ? (
          <HealthResults report={report} />
        ) : (
          <p className="text-sm text-foreground-secondary">
            Not run yet. A full check can take a minute while models load.
          </p>
        )}
      </div>
    </SettingsSection>
  );
}

function HealthResults({ report }: { report: HealthReport }) {
  const overall = OVERALL[report.overall];
  const ollama = report.ollama;
  return (
    <div className="space-y-3">
      <p className="flex flex-wrap items-center gap-2 text-sm">
        <StatusBadge kind={overall.kind} label={overall.label} />
        {ollama.reachable ? (
          <span className="text-foreground-secondary">
            Ollama {ollama.version} · {formatMs(ollama.latencyMs)}
          </span>
        ) : (
          <span className="text-danger">Ollama isn&apos;t reachable.</span>
        )}
      </p>
      <table className="w-full text-sm">
        <thead>
          <tr className="text-left text-xs text-foreground-muted">
            <th scope="col" className="pb-1 font-medium">
              Task
            </th>
            <th scope="col" className="pb-1 font-medium">
              Model
            </th>
            <th scope="col" className="pb-1 font-medium">
              Result
            </th>
          </tr>
        </thead>
        <tbody className="divide-y divide-border">
          {report.tasks.map((t) => {
            const { probe, warnings } = t;
            return (
              <tr key={t.task} className="align-top">
                <td className="py-1.5 pr-3">{t.label}</td>
                <td className="py-1.5 pr-3 font-mono text-xs">{t.model}</td>
                <td className="space-y-1 py-1.5">
                  {probe.ok ? (
                    <StatusBadge
                      kind={warnings.length > 0 ? "warning" : "success"}
                      label={`OK · ${formatMs(probe.totalMs)}${probe.embeddingDim ? ` · ${probe.embeddingDim} dims` : ""}`}
                    />
                  ) : (
                    <StatusBadge
                      kind="danger"
                      label={!t.installed ? "Not installed" : (probe.error?.detail ?? "Failed")}
                    />
                  )}
                  {warnings.map((w) => (
                    <p key={w} className="text-xs text-warning">
                      {w}
                    </p>
                  ))}
                  {t.hint?.startsWith("ollama ") ? (
                    <CopyCommand command={t.hint} className="max-w-64" />
                  ) : t.hint ? (
                    <p className="text-xs text-foreground-secondary">{t.hint}</p>
                  ) : null}
                </td>
              </tr>
            );
          })}
        </tbody>
      </table>
    </div>
  );
}
