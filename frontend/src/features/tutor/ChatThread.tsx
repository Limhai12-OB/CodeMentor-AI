"use client";

import { useInfiniteQuery, useQueryClient } from "@tanstack/react-query";
import { Send, Sparkles, Square, Trash2, TriangleAlert, X } from "lucide-react";
import { useEffect, useRef, useState } from "react";
import { AiMarkdown, type Cite } from "@/components/markdown/AiMarkdown";
import { ConfirmDialog } from "@/components/common/ConfirmDialog";
import { ErrorState } from "@/components/common/ErrorState";
import { Button } from "@/components/ui/button";
import { Skeleton } from "@/components/ui/skeleton";
import { api, unwrap, type Schemas } from "@/lib/api/client";
import { cn } from "@/lib/utils";
import { isActive, useGenerationStream, waitingMessage } from "@/features/code/useGenerationStream";

export type ChatMessage = Schemas["ChatMessage"];
export interface ChatContextChip {
  label: string;
  context: { path?: string; startLine?: number; endLine?: number; symbolId?: string };
}

const messagesKey = (projectId: string) => ["projects", projectId, "chat"] as const;

/**
 * Tutor conversation (S5 Chat tab, S5b; FR-080–FR-081): history (newest loaded first, shown oldest
 * first), streaming answers with citations, limited-evidence banners, an optional removable context
 * chip, Stop, and Clear conversation (confirmed).
 */
/** Starting points for an empty conversation. They work for any project: the tutor answers from its code. */
const EXAMPLE_QUESTIONS = [
  "What does this project do?",
  "Where does a request enter the application?",
  "How is data saved?",
  "Where are inputs validated?",
];

export function ChatThread({
  projectId,
  contextChip,
  onRemoveContext,
  onCite,
  className,
  autoFocus,
}: {
  projectId: string;
  contextChip?: ChatContextChip | null;
  onRemoveContext?: () => void;
  onCite?: (c: Cite) => void;
  className?: string;
  autoFocus?: boolean;
}) {
  const client = useQueryClient();
  const messages = useInfiniteQuery({
    queryKey: messagesKey(projectId),
    queryFn: ({ pageParam, signal }) =>
      unwrap(
        api.GET("/api/v1/projects/{projectId}/chat/messages", {
          params: { path: { projectId }, query: { limit: 30, cursor: pageParam ?? undefined } },
          signal,
        }),
      ),
    initialPageParam: null as string | null,
    getNextPageParam: (last) => last.nextCursor,
  });
  const { state, start, stop, reset } = useGenerationStream();
  const [draft, setDraft] = useState("");
  const [pending, setPending] = useState<string | null>(null);
  const [confirmClear, setConfirmClear] = useState(false);
  const bottom = useRef<HTMLDivElement>(null);
  const active = isActive(state.phase);

  const history = (messages.data?.pages ?? [])
    .flatMap((p) => p.items)
    .slice()
    .reverse();

  useEffect(() => {
    if (state.phase === "done") {
      void client.invalidateQueries({ queryKey: messagesKey(projectId) }).then(() => {
        setPending(null);
        reset();
      });
    }
  }, [state.phase, client, projectId, reset]);

  useEffect(() => {
    bottom.current?.scrollIntoView?.({ block: "end" });
  }, [history.length, state.text, pending]);

  const send = (text: string = draft) => {
    const content = text.trim();
    if (!content || active) return;
    setPending(content);
    setDraft("");
    void start(`/api/v1/projects/${projectId}/chat/messages`, {
      content,
      context: contextChip?.context,
    });
  };

  const clear = async () => {
    await api.DELETE("/api/v1/projects/{projectId}/chat/messages", {
      params: { path: { projectId }, query: { confirm: true } },
    });
    await client.invalidateQueries({ queryKey: messagesKey(projectId) });
  };

  const paths = new Map<string, string>();
  for (const m of history) {
    for (const e of m.evidence) paths.set(e.fileId, e.path);
    for (const c of m.citations) paths.set(c.fileId, c.path);
  }
  for (const e of state.meta?.evidence ?? []) paths.set(e.fileId, e.path);

  return (
    <div className={cn("flex h-full min-h-0 flex-col", className)}>
      <div className="min-h-0 flex-1 overflow-y-auto p-3" aria-live="polite">
        {messages.isPending ? <Skeleton className="h-24" /> : null}
        {messages.isError ? (
          <ErrorState error={messages.error} onRetry={() => void messages.refetch()} />
        ) : null}
        {messages.hasNextPage ? (
          <Button
            size="sm"
            variant="ghost"
            onClick={() => void messages.fetchNextPage()}
            disabled={messages.isFetchingNextPage}
          >
            Load earlier messages
          </Button>
        ) : null}
        {!messages.isPending && history.length === 0 && !pending ? (
          <div className="flex flex-col items-center gap-4 px-2 py-8 text-center">
            <span className="grid size-10 place-items-center rounded-full bg-ai-subtle text-ai">
              <Sparkles className="size-5" aria-hidden="true" />
            </span>
            <div className="space-y-1">
              <p className="font-medium text-foreground">Ask anything about this project</p>
              <p className="max-w-md text-sm text-foreground-secondary">
                Answers cite the code they rely on, so you can open every source.
              </p>
            </div>
            <ul
              aria-label="Example questions"
              className="flex max-w-xl flex-wrap justify-center gap-2"
            >
              {EXAMPLE_QUESTIONS.map((q) => (
                <li key={q}>
                  <button
                    type="button"
                    disabled={active}
                    onClick={() => send(q)}
                    className="rounded-full border border-border bg-surface-2 px-3 py-1.5 text-sm text-foreground-secondary transition-colors hover:border-border-strong hover:text-foreground disabled:opacity-50"
                  >
                    {q}
                  </button>
                </li>
              ))}
            </ul>
          </div>
        ) : null}
        <ol className="flex flex-col gap-3">
          {history.map((m) => (
            <li key={m.id}>
              <Bubble
                role={m.role}
                limited={m.limitedEvidence}
                model={m.model}
                stopped={m.outcome === "STOPPED"}
              >
                {m.role === "USER" ? (
                  <p className="text-sm whitespace-pre-wrap">{m.content}</p>
                ) : (
                  <AiMarkdown
                    markdown={m.content}
                    resolvePath={(id) => paths.get(id)}
                    onCite={onCite}
                  />
                )}
              </Bubble>
            </li>
          ))}
          {pending ? (
            <li>
              <Bubble role="USER">
                <p className="text-sm whitespace-pre-wrap">{pending}</p>
              </Bubble>
            </li>
          ) : null}
          {pending && state.phase !== "idle" ? (
            <li>
              <Bubble
                role="ASSISTANT"
                limited={state.meta?.limitedEvidence ?? false}
                model={state.meta?.model ?? null}
              >
                {state.phase === "error" && state.error ? (
                  <ErrorState title="The tutor couldn't answer" error={state.error} />
                ) : state.text ? (
                  <AiMarkdown
                    markdown={state.text}
                    resolvePath={(id) => paths.get(id)}
                    onCite={onCite}
                  />
                ) : (
                  <p className="text-sm text-foreground-secondary">
                    {waitingMessage(state) ?? "Thinking…"}
                  </p>
                )}
              </Bubble>
            </li>
          ) : null}
        </ol>
        <div ref={bottom} />
      </div>

      <form
        className="flex flex-col gap-2 border-t border-border p-2"
        onSubmit={(e) => {
          e.preventDefault();
          send();
        }}
      >
        {contextChip ? (
          <span className="inline-flex w-fit items-center gap-1 rounded-full bg-surface-2 px-2 py-0.5 text-xs">
            About: <span className="font-mono">{contextChip.label}</span>
            {onRemoveContext ? (
              <button
                type="button"
                onClick={onRemoveContext}
                aria-label="Remove context"
                className="rounded-full hover:bg-surface-1"
              >
                <X className="size-3" aria-hidden="true" />
              </button>
            ) : null}
          </span>
        ) : null}
        <div className="flex items-center gap-2">
          <label htmlFor={`chat-input-${projectId}`} className="sr-only">
            Ask the tutor
          </label>
          <textarea
            id={`chat-input-${projectId}`}
            value={draft}
            maxLength={4000}
            rows={2}
            autoFocus={autoFocus}
            onChange={(e) => setDraft(e.target.value)}
            onKeyDown={(e) => {
              if (e.key === "Enter" && !e.shiftKey) {
                e.preventDefault();
                send();
              }
            }}
            placeholder="Ask about this project…"
            className="min-h-11 flex-1 resize-none rounded-lg border border-input-border bg-surface-1 px-3 py-2 text-sm placeholder:text-foreground-muted"
          />
          {active ? (
            <Button
              type="button"
              variant="secondary"
              className="h-11 px-4"
              onClick={() => void stop()}
            >
              <Square aria-hidden="true" /> Stop
            </Button>
          ) : (
            <Button type="submit" className="h-11 px-4" disabled={!draft.trim()}>
              <Send aria-hidden="true" /> Send
            </Button>
          )}
        </div>
        {history.length > 0 ? (
          <Button
            type="button"
            size="sm"
            variant="ghost"
            className="w-fit"
            onClick={() => setConfirmClear(true)}
            disabled={active}
          >
            <Trash2 aria-hidden="true" /> Clear conversation
          </Button>
        ) : null}
      </form>
      <ConfirmDialog
        open={confirmClear}
        onOpenChange={setConfirmClear}
        title="Clear the conversation?"
        description="All messages with the tutor for this project are deleted. This can't be undone."
        confirmLabel="Clear conversation"
        destructive
        onConfirm={() => {
          setConfirmClear(false);
          void clear();
        }}
      />
    </div>
  );
}

function Bubble({
  role,
  limited = false,
  model = null,
  stopped = false,
  children,
}: {
  role: string;
  limited?: boolean;
  model?: string | null;
  stopped?: boolean;
  children: React.ReactNode;
}) {
  const user = role === "USER";
  return (
    <div
      className={cn(
        "rounded-lg p-3",
        user ? "ml-8 bg-primary/10" : "mr-4 border border-border bg-surface-1",
      )}
    >
      <p className="mb-1 flex items-center gap-1 text-xs text-foreground-secondary">
        {user ? (
          "You"
        ) : (
          <>
            <Sparkles className="size-3 text-primary" aria-hidden="true" /> Tutor · AI-generated
            {model ? ` · ${model}` : ""}
            {stopped ? " · stopped" : ""}
          </>
        )}
      </p>
      {!user && limited ? (
        <p
          role="note"
          className="mb-2 flex items-start gap-1.5 rounded-md border border-warning/40 bg-warning-subtle p-1.5 text-xs"
        >
          <TriangleAlert className="mt-0.5 size-3 shrink-0 text-warning" aria-hidden="true" />
          Limited evidence in this project. Treat this answer with caution.
        </p>
      ) : null}
      {children}
    </div>
  );
}
