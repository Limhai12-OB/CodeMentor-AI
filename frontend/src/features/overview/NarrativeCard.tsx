"use client";

import { useQuery, useQueryClient } from "@tanstack/react-query";
import { RefreshCw, Sparkles, Square } from "lucide-react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { useEffect } from "react";
import { AiMarkdown } from "@/components/markdown/AiMarkdown";
import { ErrorState } from "@/components/common/ErrorState";
import { Button } from "@/components/ui/button";
import { Skeleton } from "@/components/ui/skeleton";
import { api, ApiError, unwrap } from "@/lib/api/client";
import { useAiAvailability } from "@/features/ai/useAiAvailability";
import { codeHref } from "@/features/code/target";
import { isActive, useGenerationStream, waitingMessage } from "@/features/code/useGenerationStream";

/**
 * Overview AI summary (FR-048; AC-OV-03/04): generated only from the Overview's facts and the
 * README, labelled AI-generated, with validated citations that open the code, and Regenerate. When
 * AI is unavailable this card explains why and the rest of the Overview is unaffected.
 */
export function NarrativeCard({ projectId }: { projectId: string }) {
  const router = useRouter();
  const client = useQueryClient();
  const ai = useAiAvailability();
  const reason = ai.reason("EXPLANATION");
  const key = ["projects", projectId, "narrative"] as const;
  const saved = useQuery({
    queryKey: key,
    queryFn: async ({ signal }) => {
      try {
        return await unwrap(
          api.GET("/api/v1/projects/{projectId}/overview/narrative", {
            params: { path: { projectId } },
            signal,
          }),
        );
      } catch (e) {
        if (e instanceof ApiError && e.code === "NARRATIVE_NOT_GENERATED") return null;
        throw e;
      }
    },
  });
  const { state, start, stop } = useGenerationStream();
  const active = isActive(state.phase);
  useEffect(() => {
    if (state.phase === "done") void client.invalidateQueries({ queryKey: key });
    // eslint-disable-next-line react-hooks/exhaustive-deps -- key is stable per project
  }, [state.phase, client, projectId]);

  const generate = (regenerate: boolean) =>
    void start(`/api/v1/projects/${projectId}/overview/narrative`, { regenerate });
  const showStream = state.phase !== "idle";
  const markdown = showStream ? state.text : (saved.data?.markdown ?? "");
  const paths = new Map<string, string>();
  for (const e of (showStream ? state.meta?.evidence : saved.data?.evidence) ?? [])
    paths.set(e.fileId, e.path);
  for (const c of (showStream ? state.done?.citations : saved.data?.citations) ?? [])
    paths.set(c.fileId, c.path);
  const model = showStream ? state.meta?.model : saved.data?.model;

  return (
    <section
      aria-labelledby="panel-ai-summary"
      className="flex flex-col gap-3 rounded-xl border border-ai/25 bg-surface-1 bg-linear-to-br from-ai-subtle to-transparent p-5 shadow-card"
    >
      <div className="flex flex-wrap items-center justify-between gap-2">
        <h2 id="panel-ai-summary" className="text-sm font-semibold text-foreground">
          AI summary
        </h2>
        {active ? (
          <Button size="sm" variant="ghost" onClick={() => void stop()}>
            <Square aria-hidden="true" /> Stop
          </Button>
        ) : markdown && !reason ? (
          <Button size="sm" variant="ghost" onClick={() => generate(true)}>
            <RefreshCw aria-hidden="true" /> Regenerate
          </Button>
        ) : null}
      </div>
      {saved.isPending ? <Skeleton className="h-16" /> : null}
      {model && markdown ? (
        <p className="flex items-center gap-1.5 text-xs text-foreground-secondary">
          <Sparkles className="size-3 text-primary" aria-hidden="true" /> AI-generated · {model}
          {!showStream && saved.data?.stale ? " · may be outdated" : ""}
        </p>
      ) : null}
      {state.phase === "error" && state.error ? (
        <ErrorState
          title="Couldn't write the summary"
          error={state.error}
          onRetry={() => generate(true)}
        />
      ) : null}
      {(state.phase === "thinking" || state.phase === "connecting" || state.phase === "queued") &&
      !state.text ? (
        <p className="text-sm text-foreground-secondary">
          {waitingMessage(state) ?? "Writing a summary of this project…"}
        </p>
      ) : null}
      {markdown ? (
        <AiMarkdown
          markdown={markdown}
          resolvePath={(id) => paths.get(id)}
          onCite={(c) =>
            router.push(
              codeHref(projectId, { path: c.path, startLine: c.startLine, endLine: c.endLine }),
            )
          }
        />
      ) : null}
      {!saved.isPending && !markdown && !showStream ? (
        reason && ai.state !== "checking" ? (
          <p className="text-sm text-foreground-secondary">
            {reason}{" "}
            <Link href="/settings/ai" className="text-primary underline underline-offset-2">
              AI settings
            </Link>
          </p>
        ) : (
          <div className="flex flex-wrap items-center gap-3">
            <p className="text-sm text-foreground-secondary">
              A short introduction to this project, written by the local model from the facts on
              this page.
            </p>
            <Button size="sm" onClick={() => generate(false)} disabled={!!reason}>
              <Sparkles aria-hidden="true" /> Generate summary
            </Button>
          </div>
        )
      ) : null}
    </section>
  );
}
