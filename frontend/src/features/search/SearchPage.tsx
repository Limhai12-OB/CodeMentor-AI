"use client";

import { FileQuestion, Info, Loader2, Search, SearchX, TriangleAlert } from "lucide-react";
import Link from "next/link";
import { usePathname, useRouter, useSearchParams } from "next/navigation";
import { useCallback, useEffect, useMemo, useRef, useState, type KeyboardEvent } from "react";
import { EmptyState } from "@/components/common/EmptyState";
import { ErrorState } from "@/components/common/ErrorState";
import { PageHeader } from "@/components/common/PageHeader";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { NativeSelect } from "@/components/ui/native-select";
import { Skeleton } from "@/components/ui/skeleton";
import { ApiError } from "@/lib/api/client";
import { cn } from "@/lib/utils";
import { useProject } from "@/features/projects/api";
import { ProjectNav } from "@/features/projects/ProjectNav";
import { CodePreview } from "./CodePreview";
import { filesHref } from "./links";
import {
  useAnalysisStatus,
  useRebuildIndex,
  useSearch,
  type AnalysisStatus,
  type SearchInput,
  type SearchMode,
  type SearchResponse,
  type SearchResult,
} from "./api";

const MODES: { value: SearchMode; label: string }[] = [
  { value: "HYBRID", label: "Hybrid" },
  { value: "KEYWORD", label: "Keyword" },
  { value: "SEMANTIC", label: "Semantic" },
];
const ROLES = ["SOURCE", "TEST", "CONFIG", "BUILD", "DOCS"];
const KINDS = ["CLASS", "INTERFACE", "ENUM", "RECORD", "METHOD", "CONSTRUCTOR", "FIELD"];
const MATCH_LABEL: Record<string, string> = {
  KEYWORD: "Keyword",
  SEMANTIC: "Semantic",
  BOTH: "Keyword + semantic",
  SYMBOL: "Symbol",
};

/** Search state that lives in the URL (IS §3.2: filters apply immediately, URL params update). */
interface UrlState {
  q: string;
  mode: SearchMode;
  lang: string;
  path: string;
  role: string;
  kind: string;
}

function readUrl(params: URLSearchParams): UrlState {
  const mode = params.get("mode");
  return {
    q: params.get("q") ?? "",
    mode: mode === "KEYWORD" || mode === "SEMANTIC" ? mode : "HYBRID",
    lang: params.get("lang") ?? "",
    path: params.get("path") ?? "",
    role: params.get("role") ?? "",
    kind: params.get("kind") ?? "",
  };
}

/**
 * S5a Search (FR-036, FR-037; SCREEN_SPECIFICATION S5a, INTERACTION_SPECIFICATION §3.2): query
 * bar with modes and filters, keyboard-navigable results with highlighted snippets, and a
 * read-only preview of the selected result. States E3, E4, E11, E12, E16, E26.
 */
export function SearchPage({ projectId }: { projectId: string }) {
  const router = useRouter();
  const pathname = usePathname();
  const params = useSearchParams();
  const url = readUrl(params);
  const [draft, setDraft] = useState(url.q);
  const [selectedIndex, setSelectedIndex] = useState(0);
  const listRef = useRef<HTMLDivElement>(null);
  const previewRef = useRef<HTMLDivElement>(null);
  const project = useProject(projectId);
  const status = useAnalysisStatus(projectId);

  const input: SearchInput | null = useMemo(
    () =>
      url.q.trim()
        ? {
            query: url.q.trim(),
            mode: url.mode,
            filters: {
              languages: url.lang ? [url.lang] : null,
              pathPrefix: url.path || null,
              roles: url.role ? [url.role] : null,
              symbolKinds: url.kind ? [url.kind] : null,
            },
          }
        : null,
    [url.q, url.mode, url.lang, url.path, url.role, url.kind],
  );
  const search = useSearch(projectId, input);
  const pages = search.data?.pages ?? [];
  const results = pages.flatMap((p) => p.items);
  const first: SearchResponse | undefined = pages[0];
  const selected = results[Math.min(selectedIndex, results.length - 1)] ?? null;

  const update = useCallback(
    (patch: Partial<UrlState>) => {
      const next = { ...readUrl(new URLSearchParams(params.toString())), ...patch };
      const qs = new URLSearchParams();
      if (next.q) qs.set("q", next.q);
      if (next.mode !== "HYBRID") qs.set("mode", next.mode);
      if (next.lang) qs.set("lang", next.lang);
      if (next.path) qs.set("path", next.path);
      if (next.role) qs.set("role", next.role);
      if (next.kind) qs.set("kind", next.kind);
      router.replace(`${pathname}${qs.size ? `?${qs.toString()}` : ""}`, { scroll: false });
      setSelectedIndex(0);
    },
    [params, pathname, router],
  );

  // Keep the input in sync when the URL changes from outside (back/forward): adjust during render.
  const [syncedQ, setSyncedQ] = useState(url.q);
  if (syncedQ !== url.q) {
    setSyncedQ(url.q);
    setDraft(url.q);
  }

  const onListKey = (e: KeyboardEvent<HTMLDivElement>) => {
    if (results.length === 0) return;
    if (e.key === "ArrowDown") {
      e.preventDefault();
      setSelectedIndex((i) => Math.min(i + 1, results.length - 1));
    } else if (e.key === "ArrowUp") {
      e.preventDefault();
      setSelectedIndex((i) => Math.max(i - 1, 0));
    } else if (e.key === "Enter" && (e.metaKey || e.ctrlKey) && selected) {
      e.preventDefault();
      router.push(filesHref(projectId, selected));
    } else if (e.key === "Enter") {
      e.preventDefault();
      previewRef.current?.focus();
    }
  };

  useEffect(() => {
    listRef.current
      ?.querySelector(`[data-index="${selectedIndex}"]`)
      ?.scrollIntoView?.({ block: "nearest" });
  }, [selectedIndex]);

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

  const hasFilters = Boolean(url.lang || url.path || url.role || url.kind);
  return (
    <div className="mx-auto flex w-full max-w-[1400px] flex-col gap-4 px-4 py-6 sm:px-6">
      <PageHeader
        title={project.data ? `Search ${project.data.name}` : "Search"}
        description="Find code by name or by describing what it does."
      />
      <ProjectNav projectId={projectId} />

      <form
        role="search"
        className="flex flex-col gap-3"
        onSubmit={(e) => {
          e.preventDefault();
          update({ q: draft.trim() });
        }}
      >
        <div className="flex flex-wrap items-center gap-2">
          <Label htmlFor="search-query" className="sr-only">
            Search query
          </Label>
          <div className="relative min-w-[16rem] flex-1">
            <Search
              className="pointer-events-none absolute top-1/2 left-2.5 size-4 -translate-y-1/2 text-foreground-muted"
              aria-hidden="true"
            />
            <Input
              id="search-query"
              value={draft}
              maxLength={500}
              placeholder="e.g. where are pets saved, or PetService.addPet"
              onChange={(e) => setDraft(e.target.value)}
              className="pl-8"
              autoComplete="off"
            />
          </div>
          <Button type="submit" disabled={!draft.trim()}>
            Search
          </Button>
          <div
            role="group"
            aria-label="Search mode"
            className="inline-flex rounded-lg border border-border bg-surface-2 p-0.5"
          >
            {MODES.map((m) => (
              <button
                key={m.value}
                type="button"
                aria-pressed={url.mode === m.value}
                onClick={() => update({ mode: m.value })}
                className={cn(
                  "rounded-md px-3 py-1 text-sm outline-none focus-visible:ring-3 focus-visible:ring-ring/50",
                  url.mode === m.value
                    ? "bg-surface-1 font-medium text-foreground shadow-sm"
                    : "text-foreground-secondary hover:text-foreground",
                )}
              >
                {m.label}
              </button>
            ))}
          </div>
        </div>
        <fieldset className="grid gap-2 sm:grid-cols-2 lg:grid-cols-4">
          <legend className="sr-only">Filters</legend>
          <Filter label="Language" id="f-lang">
            <NativeSelect
              id="f-lang"
              value={url.lang}
              onChange={(e) => update({ lang: e.target.value })}
            >
              <option value="">All languages</option>
              {(project.data?.languages ?? []).map((l) => (
                <option key={l.language} value={l.language}>
                  {l.language}
                </option>
              ))}
            </NativeSelect>
          </Filter>
          <Filter label="Path starts with" id="f-path">
            <PathFilter key={url.path} value={url.path} onCommit={(path) => update({ path })} />
          </Filter>
          <Filter label="Role" id="f-role">
            <NativeSelect
              id="f-role"
              value={url.role}
              onChange={(e) => update({ role: e.target.value })}
            >
              <option value="">All roles</option>
              {ROLES.map((r) => (
                <option key={r} value={r}>
                  {r.charAt(0) + r.slice(1).toLowerCase()}
                </option>
              ))}
            </NativeSelect>
          </Filter>
          <Filter label="Symbol kind" id="f-kind">
            <NativeSelect
              id="f-kind"
              value={url.kind}
              onChange={(e) => update({ kind: e.target.value })}
            >
              <option value="">Any symbol</option>
              {KINDS.map((k) => (
                <option key={k} value={k}>
                  {k.charAt(0) + k.slice(1).toLowerCase()}
                </option>
              ))}
            </NativeSelect>
          </Filter>
        </fieldset>
      </form>

      <IndexBanner projectId={projectId} status={status.data} response={first} mode={url.mode} />

      <div className="grid min-h-[60vh] gap-4 lg:grid-cols-[minmax(320px,2fr)_3fr]">
        <section aria-label="Search results" className="flex min-w-0 flex-col gap-2">
          {search.isFetching ? (
            <div
              className="h-0.5 w-full overflow-hidden rounded bg-surface-2"
              role="progressbar"
              aria-label="Searching"
            >
              <div className="h-full w-1/3 animate-pulse bg-primary" />
            </div>
          ) : null}
          <Results
            input={input}
            search={search}
            results={results}
            first={first}
            selectedIndex={Math.min(selectedIndex, Math.max(results.length - 1, 0))}
            onSelect={setSelectedIndex}
            onKeyDown={onListKey}
            listRef={listRef}
            projectId={projectId}
            hasFilters={hasFilters}
            onClearFilters={() => update({ lang: "", path: "", role: "", kind: "" })}
            onKeywordMode={() => update({ mode: "KEYWORD" })}
          />
        </section>
        <section
          aria-label="Preview"
          ref={previewRef}
          tabIndex={-1}
          className="min-w-0 overflow-hidden rounded-lg border border-border bg-surface-1 outline-none focus-visible:ring-3 focus-visible:ring-ring/50"
        >
          {selected ? (
            <CodePreview projectId={projectId} result={selected} />
          ) : (
            <p className="p-6 text-sm text-foreground-secondary">
              {results.length ? "Select a result to preview it." : "Results appear here."}
            </p>
          )}
        </section>
      </div>
    </div>
  );
}

function Filter({ label, id, children }: { label: string; id: string; children: React.ReactNode }) {
  return (
    <div className="flex flex-col gap-1">
      <Label htmlFor={id} className="text-xs text-foreground-secondary">
        {label}
      </Label>
      {children}
    </div>
  );
}

/** Path prefix applies on Enter or blur (not per keystroke); re-keyed when the URL value changes. */
function PathFilter({ value, onCommit }: { value: string; onCommit: (v: string) => void }) {
  const [text, setText] = useState(value);
  const commit = () => {
    if (text.trim() !== value) onCommit(text.trim());
  };
  return (
    <Input
      id="f-path"
      value={text}
      maxLength={300}
      placeholder="src/main/java/…"
      onChange={(e) => setText(e.target.value)}
      onBlur={commit}
      onKeyDown={(e) => {
        if (e.key === "Enter") {
          e.preventDefault();
          commit();
        }
      }}
    />
  );
}

/** E4 (semantic partially ready), E16 (indexing failed), KEYWORD_ONLY fallback notice. */
function IndexBanner({
  projectId,
  status,
  response,
  mode,
}: {
  projectId: string;
  status: AnalysisStatus | undefined;
  response: SearchResponse | undefined;
  mode: SearchMode;
}) {
  const rebuild = useRebuildIndex(projectId);
  if (!status) return null;
  const index = status.index;
  const building = Boolean(status.activeJob) && index.state === "BUILDING";
  if (building && index.semanticCoverage < 1) {
    const pct = Math.floor(index.semanticCoverage * 100);
    return (
      <Banner
        tone="info"
        message={`Semantic search is ${pct}% ready. Keyword results are shown for the rest.`}
      />
    );
  }
  const keywordOnly = response?.effectiveMode === "KEYWORD_ONLY" && mode !== "KEYWORD";
  const failed =
    !status.activeJob &&
    (index.state === "FAILED" ||
      (index.state === "BUILDING" && index.chunksEmbedded < index.chunksTotal));
  if (failed || keywordOnly) {
    return (
      <Banner
        tone="warning"
        message={
          failed
            ? "Analysis is complete, but semantic search is unavailable until indexing finishes."
            : "Semantic search isn't available right now (Ollama unreachable or the embedding model changed). Showing keyword results."
        }
        action={
          failed ? (
            <span className="flex items-center gap-2">
              <Button
                size="sm"
                variant="outline"
                onClick={() => rebuild.mutate()}
                disabled={rebuild.isPending}
              >
                {rebuild.isPending ? (
                  <Loader2 className="size-3.5 animate-spin" aria-hidden="true" />
                ) : null}
                Resume indexing
              </Button>
              {rebuild.isError ? (
                <span className="text-danger">{(rebuild.error as Error).message}</span>
              ) : null}
            </span>
          ) : undefined
        }
      />
    );
  }
  return null;
}

function Banner({
  tone,
  message,
  action,
}: {
  tone: "info" | "warning";
  message: string;
  action?: React.ReactNode;
}) {
  const Icon = tone === "info" ? Info : TriangleAlert;
  return (
    <div
      role="status"
      className={cn(
        "flex flex-wrap items-center justify-between gap-2 rounded-lg border px-3 py-2 text-sm",
        tone === "info" ? "border-info/40 bg-info-subtle" : "border-warning/40 bg-warning-subtle",
      )}
    >
      <span className="flex items-center gap-2">
        <Icon
          className={cn("size-4 shrink-0", tone === "info" ? "text-info" : "text-warning")}
          aria-hidden="true"
        />
        {message}
      </span>
      {action}
    </div>
  );
}

function Results({
  input,
  search,
  results,
  first,
  selectedIndex,
  onSelect,
  onKeyDown,
  listRef,
  projectId,
  hasFilters,
  onClearFilters,
  onKeywordMode,
}: {
  input: SearchInput | null;
  search: ReturnType<typeof useSearch>;
  results: SearchResult[];
  first: SearchResponse | undefined;
  selectedIndex: number;
  onSelect: (i: number) => void;
  onKeyDown: (e: KeyboardEvent<HTMLDivElement>) => void;
  listRef: React.RefObject<HTMLDivElement | null>;
  projectId: string;
  hasFilters: boolean;
  onClearFilters: () => void;
  onKeywordMode: () => void;
}) {
  if (!input) {
    return (
      <p className="rounded-lg border border-dashed border-border-strong p-6 text-sm text-foreground-secondary">
        Search by identifier (<code className="font-mono">PetService.addPet</code>) or in your own
        words (<span className="italic">where are visits booked</span>). Press Enter to search.
      </p>
    );
  }
  if (search.isError && !search.data) {
    const notReady = search.error instanceof ApiError && search.error.code === "PROJECT_NOT_READY";
    return notReady ? (
      <EmptyState
        icon={Loader2}
        title="Search is available once analysis finishes"
        description="The project is still being analyzed. You can browse its files meanwhile."
        action={
          <Link href={`/projects/${projectId}/files`} className="text-primary hover:underline">
            Explore files
          </Link>
        }
      />
    ) : (
      <ErrorState
        title="Search failed"
        error={search.error}
        onRetry={() => void search.refetch()}
      />
    );
  }
  if (search.isPending) {
    return (
      <div className="flex flex-col gap-2" aria-busy="true" aria-label="Loading results">
        {[0, 1, 2].map((i) => (
          <Skeleton key={i} className="h-24" />
        ))}
      </div>
    );
  }
  if (results.length === 0) {
    return (
      <EmptyState
        icon={SearchX}
        title={`No matches for “${input.query}”`}
        description="Try keyword mode, fewer filters, or different words."
        action={
          hasFilters ? (
            <Button variant="outline" onClick={onClearFilters}>
              Clear filters
            </Button>
          ) : undefined
        }
        secondary={
          input.mode !== "KEYWORD" ? (
            <Button variant="link" onClick={onKeywordMode}>
              Switch to keyword
            </Button>
          ) : undefined
        }
      />
    );
  }
  const activeId = results[selectedIndex] ? `result-${results[selectedIndex].chunkId}` : undefined;
  return (
    <div className={cn("flex flex-col gap-2", search.isPlaceholderData && "opacity-60")}>
      <p className="text-xs text-foreground-secondary" aria-live="polite">
        {first?.totalItems ?? results.length} result{(first?.totalItems ?? 0) === 1 ? "" : "s"}
        {first
          ? ` · ${first.effectiveMode === "KEYWORD_ONLY" ? "keyword only" : first.effectiveMode.toLowerCase()}`
          : ""}
        {first && first.semanticCoverage > 0 && first.semanticCoverage < 1
          ? ` · semantic index ${Math.floor(first.semanticCoverage * 100)}%`
          : ""}
        {" · ↑/↓ to move, Enter to preview, ⌘Enter to open"}
      </p>
      <div
        ref={listRef}
        role="listbox"
        aria-label="Results"
        aria-activedescendant={activeId}
        tabIndex={0}
        onKeyDown={onKeyDown}
        className="flex max-h-[70vh] flex-col gap-2 overflow-auto rounded-lg outline-none focus-visible:ring-3 focus-visible:ring-ring/50"
      >
        {results.map((r, i) => (
          <div
            key={r.chunkId}
            id={`result-${r.chunkId}`}
            role="option"
            aria-selected={i === selectedIndex}
            data-index={i}
            onClick={() => onSelect(i)}
            className={cn(
              "cursor-pointer rounded-lg border bg-surface-1 p-3 text-sm",
              i === selectedIndex
                ? "border-primary ring-1 ring-primary"
                : "border-border hover:border-border-strong",
            )}
          >
            <div className="flex flex-wrap items-center gap-2">
              <span className="min-w-0 truncate font-mono text-xs">
                {r.path}:{r.startLine}–{r.endLine}
              </span>
              <Badge variant="outline" className="ml-auto">
                {MATCH_LABEL[r.matchType] ?? r.matchType}
              </Badge>
            </div>
            {r.symbol ? (
              <div className="mt-1 text-xs text-foreground-secondary">
                {r.symbol.kind.toLowerCase()}{" "}
                <span className="font-medium text-foreground">{r.symbol.name}</span>
              </div>
            ) : null}
            <Snippet result={r} />
          </div>
        ))}
      </div>
      {search.hasNextPage ? (
        <Button
          variant="outline"
          onClick={() => void search.fetchNextPage()}
          disabled={search.isFetchingNextPage}
        >
          {search.isFetchingNextPage ? (
            <Loader2 className="size-4 animate-spin" aria-hidden="true" />
          ) : null}
          Load more results
        </Button>
      ) : null}
    </div>
  );
}

/** Snippet lines with highlighted term occurrences (1-based columns, end exclusive). */
export function Snippet({ result }: { result: SearchResult }) {
  const lines = result.snippet.split("\n").slice(0, 8);
  return (
    <pre className="mt-2 overflow-hidden rounded bg-surface-2 p-2 font-mono text-[12px] leading-5">
      {lines.map((line, i) => {
        const lineNo = result.startLine + i;
        const marks = result.highlights
          .filter((h) => h.line === lineNo)
          .sort((a, b) => a.startCol - b.startCol);
        const parts: React.ReactNode[] = [];
        let at = 0;
        for (const h of marks) {
          const start = h.startCol - 1;
          const end = h.endCol - 1;
          if (start < at || end > line.length) continue;
          parts.push(line.slice(at, start));
          parts.push(
            <mark key={start} className="rounded-sm bg-primary/25 text-foreground">
              {line.slice(start, end)}
            </mark>,
          );
          at = end;
        }
        parts.push(line.slice(at));
        return (
          <div key={i} className="truncate whitespace-pre">
            <span
              className="mr-3 inline-block w-8 text-right text-foreground-muted select-none"
              aria-hidden="true"
            >
              {lineNo}
            </span>
            {parts}
          </div>
        );
      })}
    </pre>
  );
}
