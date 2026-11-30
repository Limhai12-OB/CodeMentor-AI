"use client";

import { FileCode2 } from "lucide-react";
import ReactMarkdown, { type Components } from "react-markdown";
import rehypeSanitize, { defaultSchema } from "rehype-sanitize";
import { cn } from "@/lib/utils";

/** A validated citation as the server sends it: `{{cite:fileId:start-end}}`. */
export interface Cite {
  fileId: string;
  path: string;
  startLine: number;
  endLine: number;
}

const MARKER = /\{\{cite:([0-9a-f-]{36}):(\d+)-(\d+)\}\}/g;

/**
 * Sanitised rendering of AI Markdown (SECURITY_ARCHITECTURE §10, FRONTEND_ARCHITECTURE §13): no raw
 * HTML, links only to http(s) or in-page citation anchors, code as text. Canonical citation markers
 * become chips that open the cited lines; `resolvePath` names them (evidence or citations list).
 */
export function AiMarkdown({
  markdown,
  resolvePath,
  onCite,
  onCiteHover,
  className,
}: {
  markdown: string;
  resolvePath: (fileId: string) => string | undefined;
  onCite?: (c: Cite) => void;
  onCiteHover?: (c: Cite | null) => void;
  className?: string;
}) {
  const cites: Cite[] = [];
  const text = markdown.replace(MARKER, (_m, fileId: string, a: string, b: string) => {
    const path = resolvePath(fileId);
    if (!path) return ""; // never show a citation we can't name
    const c = { fileId, path, startLine: Number(a), endLine: Number(b) };
    cites.push(c);
    return `[${label(c)}](#cite-${cites.length - 1})`;
  });
  const components: Components = {
    a: ({ href, children }) => {
      const m = /^#(?:user-content-)?cite-(\d+)$/.exec(href ?? "");
      if (m) {
        const c = cites[Number(m[1])];
        if (!c) return null;
        return (
          <button
            type="button"
            onClick={() => onCite?.(c)}
            onMouseEnter={() => onCiteHover?.(c)}
            onMouseLeave={() => onCiteHover?.(null)}
            onFocus={() => onCiteHover?.(c)}
            onBlur={() => onCiteHover?.(null)}
            className="mx-0.5 inline-flex items-center gap-1 rounded bg-primary/10 px-1.5 py-0.5 align-baseline font-mono text-[11px] text-primary hover:bg-primary/20"
          >
            <FileCode2 className="size-3" aria-hidden="true" />
            {children}
            <span className="sr-only">
              , source: {c.path} lines {c.startLine} to {c.endLine}
            </span>
          </button>
        );
      }
      const safe = href && /^https?:\/\//.test(href);
      return safe ? (
        <a
          href={href}
          target="_blank"
          rel="noopener noreferrer"
          className="text-primary underline underline-offset-2"
        >
          {children} <span className="text-xs text-foreground-muted">({new URL(href).host})</span>
        </a>
      ) : (
        <span>{children}</span>
      );
    },
    img: () => null,
    h1: ({ children }) => (
      <h3 className="mt-4 text-sm font-semibold tracking-wide uppercase first:mt-0">{children}</h3>
    ),
    h2: ({ children }) => (
      <h3 className="mt-4 text-sm font-semibold tracking-wide uppercase first:mt-0">{children}</h3>
    ),
    h3: ({ children }) => <h4 className="mt-3 text-sm font-semibold first:mt-0">{children}</h4>,
    p: ({ children }) => <p className="mt-2 leading-relaxed first:mt-0">{children}</p>,
    ul: ({ children }) => <ul className="mt-2 list-disc space-y-1 pl-5">{children}</ul>,
    ol: ({ children }) => <ol className="mt-2 list-decimal space-y-1 pl-5">{children}</ol>,
    code: ({ children }) => (
      <code className="rounded bg-surface-2 px-1 font-mono text-[12px]">{children}</code>
    ),
    pre: ({ children }) => (
      <pre className="mt-2 overflow-x-auto rounded-md bg-surface-2 p-2 font-mono text-[12px]">
        {children}
      </pre>
    ),
  };
  return (
    <div className={cn("text-sm", className)}>
      <ReactMarkdown
        rehypePlugins={[
          [rehypeSanitize, { ...defaultSchema, protocols: { href: ["http", "https"] } }],
        ]}
        components={components}
        skipHtml
      >
        {text}
      </ReactMarkdown>
    </div>
  );
}

export function label(c: { path: string; startLine: number; endLine: number }): string {
  const name = c.path.slice(c.path.lastIndexOf("/") + 1);
  return c.startLine === c.endLine
    ? `${name}:${c.startLine}`
    : `${name}:${c.startLine}–${c.endLine}`;
}
