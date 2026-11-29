"use client";

import { ExternalLink, ShieldAlert } from "lucide-react";
import Link from "next/link";
import { useEffect, useRef } from "react";
import { EmptyState } from "@/components/common/EmptyState";
import { ErrorState } from "@/components/common/ErrorState";
import { Skeleton } from "@/components/ui/skeleton";
import { useFileContent } from "@/features/projects/api";
import { HighlightedLines } from "@/features/projects/HighlightedLines";
import type { SearchResult } from "./api";
import { filesHref } from "./links";

/**
 * Read-only preview of a search result: the file with the matched range marked and scrolled into
 * view (a simple viewer until Monaco arrives with Code Deep Dive, P6-10).
 */
export function CodePreview({ projectId, result }: { projectId: string; result: SearchResult }) {
  const content = useFileContent(projectId, result.path);
  const scroller = useRef<HTMLPreElement>(null);

  useEffect(() => {
    scroller.current
      ?.querySelector(`[data-line="${result.startLine}"]`)
      ?.scrollIntoView?.({ block: "center" });
  }, [content.data, result.startLine]);

  return (
    <div className="flex h-full max-h-[78vh] flex-col">
      <header className="flex flex-wrap items-center gap-2 border-b border-border px-4 py-2 text-sm">
        <span className="min-w-0 truncate font-mono">
          {result.path}:{result.startLine}–{result.endLine}
        </span>
        <Link
          href={filesHref(projectId, result)}
          className="ml-auto inline-flex items-center gap-1 text-primary hover:underline"
        >
          Open in Files <ExternalLink className="size-3.5" aria-hidden="true" />
        </Link>
      </header>
      {content.isPending ? (
        <Skeleton className="m-4 h-40" />
      ) : content.isError ? (
        <ErrorState error={content.error} onRetry={() => void content.refetch()} className="m-4" />
      ) : content.data.sensitive || content.data.content === null ? (
        <EmptyState
          icon={ShieldAlert}
          title="Content hidden"
          description="This file can't be displayed."
          className="m-4"
        />
      ) : (
        <HighlightedLines
          ref={scroller}
          path={result.path}
          content={content.data.content}
          from={result.startLine}
          to={result.endLine}
        />
      )}
    </div>
  );
}
