/** What the Deep Dive panel is about (S5 "Selecting a target"). */
export type Target =
  | { type: "FILE"; path: string }
  | {
      type: "SYMBOL";
      path: string;
      symbolId: string;
      name: string;
      kind: string;
      startLine: number;
      endLine: number;
    }
  | { type: "RANGE"; path: string; startLine: number; endLine: number };

export const MAX_RANGE_LINES = 400;

export function targetLabel(t: Target): string {
  const file = t.path.slice(t.path.lastIndexOf("/") + 1);
  if (t.type === "SYMBOL") return t.name;
  if (t.type === "RANGE") return `${file}:${t.startLine}–${t.endLine}`;
  return file;
}

/** The request target of POST /explanations. */
export function requestTarget(t: Target) {
  if (t.type === "SYMBOL") return { type: "SYMBOL", symbolId: t.symbolId };
  if (t.type === "RANGE")
    return { type: "RANGE", path: t.path, startLine: t.startLine, endLine: t.endLine };
  return { type: "FILE", path: t.path };
}

/** Chat context for the same target. */
export function chatContext(t: Target) {
  if (t.type === "SYMBOL") return { symbolId: t.symbolId };
  if (t.type === "RANGE") return { path: t.path, startLine: t.startLine, endLine: t.endLine };
  return { path: t.path };
}

/** Link to the Code workspace with a file open and a range marked (replaces the P3 Files page). */
export function codeHref(
  projectId: string,
  r: { path: string; startLine?: number; endLine?: number; symbolId?: string },
): string {
  const p = new URLSearchParams({ path: r.path });
  if (r.startLine) p.set("line", String(r.startLine));
  if (r.endLine) p.set("end", String(r.endLine));
  if (r.symbolId) p.set("symbol", r.symbolId);
  return `/projects/${projectId}/code?${p.toString()}`;
}
