"use client";

import { ErrorState } from "@/components/common/ErrorState";
import { Skeleton } from "@/components/ui/skeleton";
import { flatten, useOutline, useSymbolDetail, useSymbolRelations, type Relation } from "./api";
import type { Target } from "./target";

const CONFIDENCE: Record<string, string> = {
  EXACT: "confirmed",
  NAME_MATCH: "inferred",
  AMBIGUOUS: "one of several",
  UNRESOLVED: "unresolved",
};

/**
 * Info tab (S5): deterministic facts only, no AI, so it works while AI is unavailable. Symbol:
 * signature, annotations, modifiers, roles, routes, relations grouped by kind with confidence.
 * File: its outline.
 */
export function InfoTab({
  projectId,
  target,
  onOpen,
}: {
  projectId: string;
  target: Target | null;
  onOpen: (r: { path: string; startLine: number; endLine: number; symbolId?: string }) => void;
}) {
  if (!target)
    return (
      <p className="p-4 text-sm text-foreground-secondary">
        Select a file or symbol to see its facts.
      </p>
    );
  return target.type === "SYMBOL" ? (
    <SymbolFacts projectId={projectId} symbolId={target.symbolId} onOpen={onOpen} />
  ) : (
    <FileFacts projectId={projectId} path={target.path} onOpen={onOpen} />
  );
}

function SymbolFacts({
  projectId,
  symbolId,
  onOpen,
}: {
  projectId: string;
  symbolId: string;
  onOpen: (r: { path: string; startLine: number; endLine: number; symbolId?: string }) => void;
}) {
  const detail = useSymbolDetail(projectId, symbolId);
  const relations = useSymbolRelations(projectId, symbolId);
  if (detail.isPending) return <Skeleton className="m-3 h-40" />;
  if (detail.isError)
    return (
      <ErrorState error={detail.error} onRetry={() => void detail.refetch()} className="m-3" />
    );
  const d = detail.data;
  const groups = new Map<string, Relation[]>();
  for (const r of relations.data ?? []) {
    const key = `${r.direction === "IN" ? "← " : "→ "}${r.kind}`;
    groups.set(key, [...(groups.get(key) ?? []), r]);
  }
  return (
    <div className="flex flex-col gap-3 overflow-y-auto p-3 text-sm">
      <div>
        <p className="text-xs text-foreground-secondary">{d.kind.toLowerCase()}</p>
        <p className="font-mono break-all">{d.signature ?? d.qualifiedName}</p>
        <p className="text-xs text-foreground-muted">
          {d.path}:{d.startLine}–{d.endLine}
          {d.loc ? ` · ${d.loc} lines of code` : ""}
          {d.complexity ? ` · complexity ${d.complexity}` : ""}
        </p>
      </div>
      {d.doc ? <p className="text-foreground-secondary">{d.doc}</p> : null}
      <Facts label="Annotations" items={d.annotations.map((a) => `@${a.name}`)} mono />
      <Facts label="Modifiers" items={d.modifiers} />
      <Facts label="Roles" items={d.roles.map((r) => r.toLowerCase().replace(/_/g, " "))} />
      <Facts
        label="Routes"
        items={d.routes.map((r) => `${r.httpMethod ?? ""} ${r.path}`.trim())}
        mono
      />
      <section aria-label="Relations">
        <h3 className="text-xs font-semibold text-foreground-secondary uppercase">Relations</h3>
        {relations.isPending ? <Skeleton className="mt-1 h-16" /> : null}
        {relations.data?.length === 0 ? (
          <p className="text-xs text-foreground-secondary">None found by the analysis.</p>
        ) : null}
        {[...groups.entries()].map(([kind, rs]) => (
          <div key={kind} className="mt-2">
            <p className="text-xs text-foreground-secondary">
              {kind.toLowerCase().replace(/_/g, " ")}
            </p>
            <ul className="flex flex-col gap-0.5">
              {rs.map((r) => {
                const s = r.target.symbol;
                const name =
                  s?.name ??
                  r.target.external ??
                  r.target.unresolved ??
                  `${r.target.candidates?.length ?? 0} candidates`;
                return (
                  <li key={r.id} className="flex items-center gap-1.5 text-xs">
                    {s ? (
                      <button
                        type="button"
                        className="font-mono hover:underline"
                        onClick={() =>
                          onOpen({
                            path: s.path,
                            startLine: s.startLine,
                            endLine: s.endLine,
                            symbolId: s.id,
                          })
                        }
                      >
                        {name}
                      </button>
                    ) : (
                      <span className="font-mono text-foreground-secondary">{name}</span>
                    )}
                    <span className="rounded bg-surface-2 px-1 text-[10px] text-foreground-secondary">
                      {CONFIDENCE[r.confidence] ?? r.confidence}
                    </span>
                  </li>
                );
              })}
            </ul>
          </div>
        ))}
      </section>
    </div>
  );
}

function FileFacts({
  projectId,
  path,
  onOpen,
}: {
  projectId: string;
  path: string;
  onOpen: (r: { path: string; startLine: number; endLine: number; symbolId?: string }) => void;
}) {
  const outline = useOutline(projectId, path);
  if (outline.isPending) return <Skeleton className="m-3 h-40" />;
  if (outline.isError) return <ErrorState error={outline.error} className="m-3" />;
  const symbols = flatten(outline.data);
  return (
    <div className="flex flex-col gap-2 overflow-y-auto p-3 text-sm">
      <p className="font-mono text-xs break-all">{path}</p>
      {symbols.length === 0 ? (
        <p className="text-xs text-foreground-secondary">No declarations found in this file.</p>
      ) : (
        <ul className="flex flex-col gap-0.5 text-xs">
          {symbols.map((s) => (
            <li key={s.id}>
              <button
                type="button"
                className="hover:underline"
                onClick={() =>
                  onOpen({ path, startLine: s.startLine, endLine: s.endLine, symbolId: s.id })
                }
              >
                <span className="text-foreground-secondary">{s.kind.toLowerCase()}</span>{" "}
                <span className="font-mono">{s.name}</span>{" "}
                <span className="text-foreground-muted">
                  {s.startLine}–{s.endLine}
                </span>
              </button>
            </li>
          ))}
        </ul>
      )}
    </div>
  );
}

function Facts({ label, items, mono = false }: { label: string; items: string[]; mono?: boolean }) {
  if (items.length === 0) return null;
  return (
    <div>
      <h3 className="text-xs font-semibold text-foreground-secondary uppercase">{label}</h3>
      <p className={mono ? "font-mono text-xs" : "text-xs"}>{items.join(", ")}</p>
    </div>
  );
}
