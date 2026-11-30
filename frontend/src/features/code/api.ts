"use client";

import { useQuery } from "@tanstack/react-query";
import { api, unwrap, type Schemas } from "@/lib/api/client";

export type SymbolNode = Schemas["SymbolNode"];
export type SymbolDetail = Schemas["SymbolDetail"];
export type Relation = Schemas["Relation"];

/** Symbols of a file as a tree (outline, code lenses, breadcrumb). */
export function useOutline(projectId: string, path: string | null) {
  return useQuery({
    queryKey: ["projects", projectId, "outline", path ?? ""],
    queryFn: ({ signal }) =>
      unwrap(
        api.GET("/api/v1/projects/{projectId}/files/outline", {
          params: { path: { projectId }, query: { path: path ?? "" } },
          signal,
        }),
      ),
    enabled: path !== null,
    staleTime: 60_000,
  });
}

export function useSymbolDetail(projectId: string, symbolId: string | null) {
  return useQuery({
    queryKey: ["projects", projectId, "symbol", symbolId ?? ""],
    queryFn: ({ signal }) =>
      unwrap(
        api.GET("/api/v1/projects/{projectId}/symbols/{symbolId}", {
          params: { path: { projectId, symbolId: symbolId ?? "" } },
          signal,
        }),
      ),
    enabled: symbolId !== null,
  });
}

export function useSymbolRelations(projectId: string, symbolId: string | null) {
  return useQuery({
    queryKey: ["projects", projectId, "symbol", symbolId ?? "", "relations"],
    queryFn: ({ signal }) =>
      unwrap(
        api.GET("/api/v1/projects/{projectId}/symbols/{symbolId}/relations", {
          params: { path: { projectId, symbolId: symbolId ?? "" }, query: {} },
          signal,
        }),
      ),
    enabled: symbolId !== null,
  });
}

/** Flattens an outline tree in reading order (synthetic symbols left out). */
export function flatten(nodes: SymbolNode[]): SymbolNode[] {
  const out: SymbolNode[] = [];
  const walk = (ns: SymbolNode[]) => {
    for (const n of ns) {
      if (!n.synthetic) out.push(n);
      walk(n.children);
    }
  };
  walk(nodes);
  return out.sort((a, b) => a.startLine - b.startLine);
}

/** The innermost symbol containing a line (for the breadcrumb). */
export function enclosingPath(nodes: SymbolNode[], line: number): SymbolNode[] {
  for (const n of nodes) {
    if (n.startLine <= line && line <= n.endLine) return [n, ...enclosingPath(n.children, line)];
  }
  return [];
}
