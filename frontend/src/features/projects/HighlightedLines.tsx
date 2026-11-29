"use client";

import { forwardRef } from "react";
import { cn } from "@/lib/utils";

interface HighlightedLinesProps {
  path: string;
  content: string;
  /** 1-based inclusive range to mark (optional). */
  from?: number | null;
  to?: number | null;
}

/** Plain-text code with line numbers; an optional line range is marked (search results, links). */
export const HighlightedLines = forwardRef<HTMLPreElement, HighlightedLinesProps>(
  function HighlightedLines({ path, content, from, to }, ref) {
    const lines = content.split(/\r\n|\n|\r/);
    const marked = (n: number) => from != null && to != null && n >= from && n <= to;
    return (
      <pre
        ref={ref}
        className="flex-1 overflow-auto p-0 font-mono text-[13px] leading-5"
        tabIndex={0}
        aria-label={`Content of ${path}${from != null && to != null ? `, lines ${from} to ${to} marked` : ""}`}
      >
        <code className="grid grid-cols-[auto_1fr]">
          {lines.map((line, i) => (
            <span key={i} className="contents" data-line={i + 1}>
              <span
                className={cn(
                  "px-3 text-right text-foreground-muted select-none",
                  marked(i + 1) && "bg-primary/15 text-foreground",
                )}
                aria-hidden="true"
              >
                {i + 1}
              </span>
              <span className={cn("pr-4 whitespace-pre", marked(i + 1) && "bg-primary/10")}>
                {line || " "}
              </span>
            </span>
          ))}
        </code>
      </pre>
    );
  },
);
