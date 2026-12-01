"use client";

import {
  Copy,
  FileCode2,
  FileQuestion,
  FileX,
  MessageSquare,
  ShieldAlert,
  Sparkles,
  X,
} from "lucide-react";
import dynamic from "next/dynamic";
import Link from "next/link";
import { usePathname, useRouter, useSearchParams } from "next/navigation";
import { useEffect, useMemo, useState } from "react";
import { Group, Panel, Separator, useDefaultLayout } from "react-resizable-panels";
import type { Cite } from "@/components/markdown/AiMarkdown";
import { EmptyState } from "@/components/common/EmptyState";
import { ErrorState } from "@/components/common/ErrorState";
import { Skeleton } from "@/components/ui/skeleton";
import { api, ApiError } from "@/lib/api/client";
import { cn } from "@/lib/utils";
import { useMediaQuery } from "@/components/shell/useMediaQuery";
import { useAiAvailability } from "@/features/ai/useAiAvailability";
import { useLearnerProfile } from "@/features/learning/api";
import { FileTree } from "@/features/projects/FileTree";
import { ProjectHeader } from "@/features/projects/ProjectHeader";
import { useFileContent, useMarkOpened, useProject } from "@/features/projects/api";
import { useOverview } from "@/features/overview/api";
import { ChatThread } from "@/features/tutor/ChatThread";
import { enclosingPath, flatten, useOutline, type SymbolNode } from "./api";
import { ExplainTab, type Depth } from "./ExplainTab";
import { InfoTab } from "./InfoTab";
import { chatContext, MAX_RANGE_LINES, targetLabel, type Target } from "./target";
import type { ContextAction, LineRange } from "./CodeViewer";

const CodeViewer = dynamic(() => import("./CodeViewer").then((m) => m.CodeViewer), {
  ssr: false,
  loading: () => <Skeleton className="m-2 h-64" />,
});

type PanelTab = "explain" | "chat" | "info";
type Segment = "files" | "code" | "panel";

/**
 * Code Deep Dive (S5; FR-071–FR-083): explorer (files + outline), editor (tabs, breadcrumb, Monaco,
 * status bar, selection toolbar) and the Deep Dive panel (Explain / Chat / Info). The URL holds
 * `path`, `line`, `end`, `symbol` and `panel`, so every view is linkable. Below `lg` the panes become
 * segments (Files · Code · Explain).
 */
export function CodeWorkspace({ projectId }: { projectId: string }) {
  const router = useRouter();
  const pathname = usePathname();
  const params = useSearchParams();
  const project = useProject(projectId);
  const markOpened = useMarkOpened().mutate;
  const wide = useMediaQuery("(min-width: 1024px)");
  const ai = useAiAvailability();
  const profile = useLearnerProfile(projectId);

  const path = params.get("path");
  const lineParam = positive(params.get("line"));
  const endParam = positive(params.get("end"));
  const symbolParam = params.get("symbol");
  const panel = (params.get("panel") as PanelTab | null) ?? "explain";

  const [tabs, setTabs] = useState<string[]>(path ? [path] : []);
  const [segment, setSegment] = useState<Segment>(path ? "code" : "files");
  const [stateTarget, setTarget] = useState<Target | null>(
    path ? initialTarget(path, lineParam, endParam) : null,
  );
  const [cited, setCited] = useState<Cite[]>([]);
  const [hovered, setHovered] = useState<Cite | null>(null);
  const [reveal, setReveal] = useState<{ line: number; nonce: number } | null>(
    lineParam ? { line: lineParam, nonce: 0 } : null,
  );
  const [selection, setSelection] = useState<(LineRange & { top: number; left: number }) | null>(
    null,
  );
  const [chatChip, setChatChip] = useState<Target | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const layout = useDefaultLayout({ id: "codementor-code-workspace", storage: layoutStorage });

  useEffect(() => {
    markOpened(projectId);
  }, [projectId, markOpened]);

  const content = useFileContent(projectId, path);
  const outline = useOutline(
    projectId,
    path && content.data && !content.data.sensitive ? path : null,
  );
  const symbols = useMemo(() => flatten(outline.data ?? []), [outline.data]);

  // A `symbol` URL parameter selects that symbol as the target once the outline is known.
  const urlSymbol = symbolParam && path ? symbols.find((x) => x.id === symbolParam) : undefined;
  const target: Target | null =
    urlSymbol && path && !(stateTarget?.type === "SYMBOL" && stateTarget.symbolId === urlSymbol.id)
      ? symbolTarget(path, urlSymbol)
      : stateTarget;

  const setUrl = (patch: Record<string, string | null>) => {
    const next = new URLSearchParams(params.toString());
    for (const [k, v] of Object.entries(patch)) {
      if (v === null) next.delete(k);
      else next.set(k, v);
    }
    router.replace(`${pathname}?${next.toString()}`, { scroll: false });
  };

  const openFile = (
    p: string,
    range?: { startLine: number; endLine: number },
    symbolId?: string,
  ) => {
    setTabs((t) => (t.includes(p) ? t : [...t.slice(-7), p]));
    setSegment("code");
    setSelection(null);
    if (range) setReveal({ line: range.startLine, nonce: Date.now() });
    setUrl({
      path: p,
      line: range ? String(range.startLine) : null,
      end: range ? String(range.endLine) : null,
      symbol: symbolId ?? null,
    });
    if (p !== path) setCited((c) => c);
  };

  const chooseTarget = (t: Target, extra: Record<string, string | null> = {}) => {
    setTarget(t);
    setUrl({
      ...extra,
      path: t.path,
      symbol: t.type === "SYMBOL" ? t.symbolId : null,
      line: t.type === "FILE" ? null : String(t.startLine),
      end: t.type === "FILE" ? null : String(t.endLine),
    });
    // Narrow layout: explain actions open the Explain segment; choosing a file or symbol shows the code (S5).
    if (!wide) setSegment("panel" in extra ? "panel" : "code");
  };

  const onCite = (c: Cite) => {
    openFile(c.path, { startLine: c.startLine, endLine: c.endLine });
    setHovered(c);
  };

  const closeTab = (p: string) => {
    const rest = tabs.filter((t) => t !== p);
    setTabs(rest);
    if (p === path) setUrl({ path: rest.at(-1) ?? null, line: null, end: null, symbol: null });
  };

  /** Ctrl/Cmd-click: open the definition of the word under the pointer (FR-074). */
  const goToDefinition = async (pos: { line: number; column: number }) => {
    if (!path) return;
    const { data, response } = await api.GET("/api/v1/projects/{projectId}/definition", {
      params: { path: { projectId }, query: { path, line: pos.line, column: pos.column } },
    });
    if (data) {
      setNotice(null);
      openFile(
        data.path,
        { startLine: data.startLine, endLine: data.endLine },
        data.symbolId ?? undefined,
      );
    } else {
      setNotice(
        response.status === 404
          ? "No definition found in this project for that name."
          : "Couldn't look up the definition.",
      );
    }
  };

  /** Editor context menu (S5): explain / relations / search for what's under the cursor. */
  const contextAction = (
    action: ContextAction,
    at: { line: number; column: number; word: string | null; selection: LineRange | null },
  ) => {
    if (!path) return;
    const inner = enclosingPath(outline.data ?? [], at.line).at(-1);
    if (action === "find-references") {
      if (at.word) router.push(`/projects/${projectId}/search?q=${encodeURIComponent(at.word)}`);
      return;
    }
    if (action === "explain-selection") {
      const sel = at.selection ?? { startLine: at.line, endLine: at.line };
      if (sel.endLine - sel.startLine + 1 > MAX_RANGE_LINES) {
        setNotice(`Select at most ${MAX_RANGE_LINES} lines to explain, or choose a symbol.`);
        return;
      }
      chooseTarget({ type: "RANGE", path, ...sel }, { panel: "explain" });
      return;
    }
    const t: Target = inner ? symbolTarget(path, inner) : { type: "FILE", path };
    chooseTarget(t, { panel: action === "show-relations" ? "info" : "explain" });
  };

  if (
    project.isError &&
    project.error instanceof ApiError &&
    project.error.code === "PROJECT_NOT_FOUND"
  ) {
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

  const file = content.data;
  const sensitive = !!file?.sensitive;
  const explainReason = sensitive
    ? "This file may contain secrets, so AI features are turned off for it."
    : ai.reason(target?.type === "FILE" ? "EXPLANATION_DEEP" : "EXPLANATION");
  const depth = (profile.data?.level as Depth | undefined) ?? "INTERMEDIATE";
  const breadcrumb = path && lineParam ? enclosingPath(outline.data ?? [], lineParam) : [];
  const citedHere = cited
    .filter((c) => c.path === path)
    .map((c) => ({ startLine: c.startLine, endLine: c.endLine }));
  const hoveredHere =
    hovered && hovered.path === path
      ? { startLine: hovered.startLine, endLine: hovered.endLine }
      : null;
  const targetHere =
    target && target.path === path && target.type !== "FILE"
      ? { startLine: target.startLine, endLine: target.endLine }
      : null;

  const explorer = (
    <nav
      aria-label="Explorer"
      className="flex h-full min-h-0 flex-col overflow-hidden bg-surface-1"
    >
      <div className="min-h-0 flex-1 overflow-auto p-2">
        <FileTree
          projectId={projectId}
          selected={path}
          onSelect={(n) => {
            openFile(n.path);
            chooseTarget({ type: "FILE", path: n.path });
          }}
        />
      </div>
      {path && symbols.length > 0 ? (
        <section
          aria-label="Outline"
          className="max-h-[40%] overflow-auto border-t border-border p-2"
        >
          <h2 className="mb-1 text-xs font-semibold text-foreground-secondary uppercase">
            Outline
          </h2>
          <ul className="flex flex-col text-xs">
            {symbols.map((s) => (
              <li key={s.id}>
                <button
                  type="button"
                  aria-current={
                    target?.type === "SYMBOL" && target.symbolId === s.id ? "true" : undefined
                  }
                  onClick={() => {
                    setReveal({ line: s.startLine, nonce: Date.now() });
                    chooseTarget(symbolTarget(path, s));
                  }}
                  className={cn(
                    "w-full truncate rounded px-1 py-0.5 text-left hover:bg-surface-2",
                    target?.type === "SYMBOL" &&
                      target.symbolId === s.id &&
                      "bg-surface-2 font-medium",
                  )}
                  style={{ paddingLeft: `${4 + depthOf(outline.data ?? [], s.id) * 10}px` }}
                >
                  <span className="text-foreground-muted">{kindIcon(s.kind)}</span> {s.name}
                </button>
              </li>
            ))}
          </ul>
        </section>
      ) : null}
    </nav>
  );

  const editor = (
    <section aria-label="Editor" className="flex h-full min-h-0 flex-col bg-surface-1">
      {tabs.length > 0 ? (
        <ul aria-label="Open files" className="flex overflow-x-auto border-b border-border text-xs">
          {tabs.map((t) => (
            <li
              key={t}
              className={cn(
                "flex items-center border-r border-border",
                t === path && "bg-surface-2",
              )}
            >
              <button
                type="button"
                aria-current={t === path ? "page" : undefined}
                onClick={() => openFile(t)}
                className="px-3 py-1.5 font-mono"
                title={t}
              >
                {t.slice(t.lastIndexOf("/") + 1)}
              </button>
              <button
                type="button"
                onClick={() => closeTab(t)}
                aria-label={`Close ${t}`}
                className="mr-1 rounded p-0.5 hover:bg-surface-1"
              >
                <X className="size-3" aria-hidden="true" />
              </button>
            </li>
          ))}
        </ul>
      ) : null}
      {path ? (
        <nav
          aria-label="Breadcrumb"
          className="truncate border-b border-border px-3 py-1 text-xs text-foreground-secondary"
        >
          {path.split("/").join(" › ")}
          {breadcrumb.map((s) => ` › ${s.name}`).join("")}
        </nav>
      ) : null}
      <div className="relative min-h-0 flex-1">
        {!path ? (
          <CodeStart projectId={projectId} onOpen={(p) => openFile(p)} />
        ) : content.isPending ? (
          <Skeleton className="m-2 h-64" />
        ) : content.isError ? (
          <ErrorState
            error={content.error}
            onRetry={() => void content.refetch()}
            className="m-4"
          />
        ) : file!.sensitive ? (
          <EmptyState
            icon={ShieldAlert}
            title="Content hidden"
            description={`This file looks like it contains secrets (${file!.sensitiveReason}). It's excluded from AI processing and never shown.`}
            className="m-4"
          />
        ) : file!.binary || file!.tooLarge || file!.content === null ? (
          <EmptyState
            icon={FileX}
            title={file!.binary ? "Binary file" : "File too large to display"}
            description={
              file!.binary
                ? "Binary files can't be shown as text."
                : "Files over 1 MB aren't displayed or analysed."
            }
            className="m-4"
          />
        ) : (
          <>
            <CodeViewer
              path={file!.path}
              language={file!.language}
              content={file!.content}
              maskedRanges={file!.maskedRanges}
              target={targetHere}
              cited={citedHere}
              hovered={hoveredHere}
              reveal={reveal}
              lenses={symbols
                .filter((s) => s.kind !== "FIELD" && s.kind !== "PROPERTY")
                .map((s) => ({ id: s.id, name: s.name, line: s.startLine }))}
              onLens={(l) => {
                const s = symbols.find((x) => x.id === l.id);
                if (s) chooseTarget(symbolTarget(path, s), { panel: "explain" });
              }}
              onSelection={setSelection}
              onDefinition={(pos) => void goToDefinition(pos)}
              onContextAction={contextAction}
            />
            {selection ? (
              <SelectionToolbar
                selection={selection}
                path={path}
                onExplain={() =>
                  chooseTarget(
                    {
                      type: "RANGE",
                      path,
                      startLine: selection.startLine,
                      endLine: selection.endLine,
                    },
                    { panel: "explain" },
                  )
                }
                onAsk={() => {
                  setChatChip({
                    type: "RANGE",
                    path,
                    startLine: selection.startLine,
                    endLine: selection.endLine,
                  });
                  setUrl({ panel: "chat" });
                  if (!wide) setSegment("panel");
                }}
              />
            ) : null}
          </>
        )}
      </div>
      {file && !file.sensitive && file.content !== null ? (
        <footer className="flex gap-3 border-t border-border px-3 py-1 text-[11px] text-foreground-secondary">
          <span>{file.language ?? "text"}</span>
          <span>{file.lineCount} lines</span>
          {file.maskedRanges.length > 0 ? (
            <span>{file.maskedRanges.length} secret value(s) masked</span>
          ) : null}
          <span>{symbols.length} symbols</span>
          {notice ? (
            <span role="status" className="ml-auto text-warning">
              {notice}
            </span>
          ) : null}
        </footer>
      ) : null}
    </section>
  );

  const deepDive = (
    <aside aria-label="Deep Dive" className="flex h-full min-h-0 flex-col bg-surface-1">
      <div role="tablist" aria-label="Deep Dive" className="flex border-b border-border text-sm">
        {(["explain", "chat", "info"] as const).map((t) => (
          <button
            key={t}
            type="button"
            role="tab"
            aria-selected={panel === t}
            onClick={() => setUrl({ panel: t })}
            className={cn(
              "px-3 py-2 capitalize",
              panel === t ? "border-b-2 border-primary font-medium" : "text-foreground-secondary",
            )}
          >
            {t}
          </button>
        ))}
      </div>
      <div className="min-h-0 flex-1">
        {/* Explain stays mounted so a running answer isn't lost when switching tabs. */}
        <div className={cn("h-full", panel !== "explain" && "hidden")}>
          <ExplainTab
            projectId={projectId}
            target={target}
            defaultDepth={depth}
            disabledReason={explainReason}
            onCite={onCite}
            onCiteHover={setHovered}
            onCitedRanges={setCited}
            onOpenSymbol={(r) =>
              openFile(r.path, { startLine: r.line, endLine: r.line }, r.symbolId)
            }
            onAskFollowUp={() => {
              setChatChip(target);
              setUrl({ panel: "chat" });
            }}
          />
        </div>
        {panel === "chat" ? (
          <ChatThread
            projectId={projectId}
            contextChip={
              chatChip ? { label: targetLabel(chatChip), context: chatContext(chatChip) } : null
            }
            onRemoveContext={() => setChatChip(null)}
            onCite={onCite}
            autoFocus
          />
        ) : null}
        {panel === "info" ? (
          <InfoTab
            projectId={projectId}
            target={target}
            onOpen={(r) =>
              openFile(r.path, { startLine: r.startLine, endLine: r.endLine }, r.symbolId)
            }
          />
        ) : null}
      </div>
    </aside>
  );

  return (
    <div className="flex h-[calc(100dvh-3.5rem)] flex-col gap-3 px-2 pt-3 pb-2 sm:px-8 sm:pt-4">
      <ProjectHeader projectId={projectId} section="Code" compact />
      {wide ? (
        <Group
          orientation="horizontal"
          defaultLayout={layout.defaultLayout}
          onLayoutChanged={layout.onLayoutChanged}
          className="min-h-0 flex-1 overflow-hidden rounded-lg border border-border"
        >
          <Panel id="explorer" defaultSize="20" minSize="12" collapsible>
            {explorer}
          </Panel>
          <Separator className="w-px bg-border hover:bg-primary data-[separator=active]:bg-primary" />
          <Panel id="editor" defaultSize="50" minSize="25">
            {editor}
          </Panel>
          <Separator className="w-px bg-border hover:bg-primary data-[separator=active]:bg-primary" />
          <Panel id="deep-dive" defaultSize="30" minSize="20" collapsible>
            {deepDive}
          </Panel>
        </Group>
      ) : (
        <div className="flex min-h-0 flex-1 flex-col overflow-hidden rounded-lg border border-border">
          <div
            role="tablist"
            aria-label="Workspace"
            className="flex border-b border-border text-sm"
          >
            {(
              [
                ["files", "Files"],
                ["code", "Code"],
                ["panel", "Explain"],
              ] as const
            ).map(([s, label]) => (
              <button
                key={s}
                type="button"
                role="tab"
                aria-selected={segment === s}
                onClick={() => setSegment(s)}
                className={cn(
                  "flex-1 py-2",
                  segment === s
                    ? "border-b-2 border-primary font-medium"
                    : "text-foreground-secondary",
                )}
              >
                {label}
              </button>
            ))}
          </div>
          <div className="min-h-0 flex-1">
            <div className={cn("h-full", segment !== "files" && "hidden")}>{explorer}</div>
            <div className={cn("h-full", segment !== "code" && "hidden")}>{editor}</div>
            <div className={cn("h-full", segment !== "panel" && "hidden")}>{deepDive}</div>
          </div>
        </div>
      )}
    </div>
  );
}

function SelectionToolbar({
  selection,
  path,
  onExplain,
  onAsk,
}: {
  selection: LineRange & { top: number; left: number };
  path: string;
  onExplain: () => void;
  onAsk: () => void;
}) {
  const lines = selection.endLine - selection.startLine + 1;
  const tooLarge = lines > MAX_RANGE_LINES;
  const [copied, setCopied] = useState(false);
  return (
    <div
      role="toolbar"
      aria-label="Selection"
      className="absolute z-10 flex items-center gap-1 rounded-md border border-border bg-surface-1 p-1 text-xs shadow-md"
      style={{
        top: Math.max(4, selection.top + 24),
        left: Math.max(48, Math.min(selection.left, 400)),
      }}
    >
      {tooLarge ? (
        <span className="px-1 text-foreground-secondary">
          Selection too large ({lines} lines). Choose a symbol.
        </span>
      ) : (
        <>
          <button
            type="button"
            onClick={onExplain}
            className="flex items-center gap-1 rounded px-1.5 py-1 hover:bg-surface-2"
          >
            <Sparkles className="size-3 text-primary" aria-hidden="true" /> Explain selection
          </button>
          <button
            type="button"
            onClick={onAsk}
            className="flex items-center gap-1 rounded px-1.5 py-1 hover:bg-surface-2"
          >
            <MessageSquare className="size-3" aria-hidden="true" /> Ask about this
          </button>
        </>
      )}
      <button
        type="button"
        onClick={() => {
          void navigator.clipboard?.writeText(
            `${path}:${selection.startLine}-${selection.endLine}`,
          );
          setCopied(true);
        }}
        className="flex items-center gap-1 rounded px-1.5 py-1 hover:bg-surface-2"
      >
        <Copy className="size-3" aria-hidden="true" /> {copied ? "Copied" : "Copy reference"}
      </button>
    </div>
  );
}

/** Pane sizes persist in localStorage; the page also renders on the server, where there is none. */
const layoutStorage = {
  getItem: (key: string) =>
    typeof window === "undefined" ? null : window.localStorage.getItem(key),
  setItem: (key: string, value: string) => {
    if (typeof window !== "undefined") window.localStorage.setItem(key, value);
  },
};

function initialTarget(path: string, line: number | null, end: number | null): Target {
  return line && end && end >= line && end - line < MAX_RANGE_LINES
    ? { type: "RANGE", path, startLine: line, endLine: end }
    : { type: "FILE", path };
}

function symbolTarget(path: string, s: SymbolNode): Target {
  return {
    type: "SYMBOL",
    path,
    symbolId: s.id,
    name: s.name,
    kind: s.kind,
    startLine: s.startLine,
    endLine: s.endLine,
  };
}

function positive(v: string | null): number | null {
  const n = Number(v);
  return Number.isInteger(n) && n > 0 ? n : null;
}

function depthOf(nodes: SymbolNode[], id: string, d = 0): number {
  for (const n of nodes) {
    if (n.id === id) return d;
    const inner = depthOf(n.children, id, d + 1);
    if (inner >= 0) return inner;
  }
  return -1;
}

function kindIcon(kind: string): string {
  if (["CLASS", "INTERFACE", "ENUM", "RECORD", "COMPONENT", "TYPE_ALIAS"].includes(kind))
    return "◆";
  if (["METHOD", "FUNCTION", "CONSTRUCTOR"].includes(kind)) return "ƒ";
  return "·";
}

/** What the empty editor shows: where to start reading, and how to ask about code. */
function CodeStart({ projectId, onOpen }: { projectId: string; onOpen: (path: string) => void }) {
  const overview = useOverview(projectId);
  const starts = [...new Set((overview.data?.entryPoints ?? []).map((e) => e.path))].slice(0, 4);
  return (
    <div className="mx-auto flex max-w-lg flex-col gap-6 p-8">
      <div className="space-y-1">
        <p className="text-lg font-semibold text-foreground">Select a file from the explorer.</p>
        <p className="text-sm text-foreground-secondary">
          Everything here is read-only. Nothing in the project is ever run.
        </p>
      </div>
      {starts.length > 0 ? (
        <div className="space-y-2">
          <p className="text-xs font-medium tracking-wide text-foreground-muted uppercase">
            Good places to start
          </p>
          <ul className="flex flex-col gap-1">
            {starts.map((p) => (
              <li key={p}>
                <button
                  type="button"
                  onClick={() => onOpen(p)}
                  className="flex w-full items-center gap-2 rounded-md border border-border bg-surface-2 px-3 py-2 text-left font-mono text-sm text-foreground hover:border-border-strong"
                >
                  <FileCode2 className="size-4 shrink-0 text-primary" aria-hidden="true" />
                  <span className="truncate">{p}</span>
                </button>
              </li>
            ))}
          </ul>
        </div>
      ) : null}
      <ul className="space-y-2 text-sm text-foreground-secondary">
        <li className="flex gap-2">
          <Sparkles className="mt-0.5 size-4 shrink-0 text-ai" aria-hidden="true" />
          Select lines, a symbol in the outline, or a whole file, then choose Explain.
        </li>
        <li className="flex gap-2">
          <MessageSquare className="mt-0.5 size-4 shrink-0 text-ai" aria-hidden="true" />
          Ask follow-up questions in the Chat tab; answers cite the code they rely on.
        </li>
      </ul>
    </div>
  );
}
