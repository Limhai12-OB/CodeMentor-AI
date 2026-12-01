import type { ModuleGraphView, ModuleNodeView } from "./api";

/** Left-to-right order of architecture layers (entry → business → data → support). */
export const LAYER_ORDER = [
  "CONTROLLER",
  "PAGE",
  "API",
  "COMPONENT",
  "SERVICE",
  "HOOK",
  "REPOSITORY",
  "ENTITY",
  "LIB",
  "CONFIG",
  "TEST",
  "OTHER",
] as const;

export const LAYER_LABEL: Record<string, string> = {
  CONTROLLER: "Controllers",
  PAGE: "Pages",
  API: "API",
  COMPONENT: "Components",
  SERVICE: "Services",
  HOOK: "Hooks",
  REPOSITORY: "Repositories",
  ENTITY: "Entities",
  LIB: "Libraries",
  CONFIG: "Configuration",
  TEST: "Tests",
  OTHER: "Other",
};

export interface PlacedNode {
  node: ModuleNodeView;
  x: number;
  y: number;
  width: number;
}

export const NODE_WIDTH = 184;
export const NODE_HEIGHT = 52;
export const COLUMN_GAP = 280;
export const ROW_GAP = 76;

/** Modules grouped by layer, in layer order, each column sorted by centrality then name. */
export function layerColumns(
  nodes: ModuleNodeView[],
): { layer: string; nodes: ModuleNodeView[] }[] {
  const rank = (l: string) => {
    const i = LAYER_ORDER.indexOf(l as (typeof LAYER_ORDER)[number]);
    return i < 0 ? LAYER_ORDER.length : i;
  };
  const byLayer = new Map<string, ModuleNodeView[]>();
  for (const n of nodes) byLayer.set(n.layer, [...(byLayer.get(n.layer) ?? []), n]);
  return [...byLayer.entries()]
    .sort(([a], [b]) => rank(a) - rank(b) || a.localeCompare(b))
    .map(([layer, list]) => ({
      layer,
      nodes: [...list].sort((a, b) => b.centrality - a.centrality || a.key.localeCompare(b.key)),
    }));
}

/**
 * Deterministic layered layout: one column per non-empty layer, nodes stacked from the top so
 * every column starts under its header. All nodes share one width so labels stay on one line.
 */
export function layout(graph: ModuleGraphView): PlacedNode[] {
  return layerColumns(graph.nodes).flatMap((column, ci) =>
    column.nodes.map((node, ri) => ({
      node,
      x: ci * COLUMN_GAP,
      y: ri * ROW_GAP,
      width: NODE_WIDTH,
    })),
  );
}

/** Column headers: the layer's name and module count, placed above each column. */
export function columnHeaders(
  graph: ModuleGraphView,
): { layer: string; x: number; count: number }[] {
  return layerColumns(graph.nodes).map((c, ci) => ({
    layer: c.layer,
    x: ci * COLUMN_GAP,
    count: c.nodes.length,
  }));
}

export type Side = "left" | "right" | "top" | "bottom";

/**
 * Which sides an edge leaves and enters, so lines take the short way instead of looping around:
 * left-to-right between columns, right-to-left when pointing back; within a column, top/bottom for
 * neighbours and out to the right for modules farther apart.
 */
export function edgeSides(from: PlacedNode, to: PlacedNode): { source: Side; target: Side } {
  if (to.x > from.x) return { source: "right", target: "left" };
  if (to.x < from.x) return { source: "left", target: "right" };
  // Same column: neighbours connect directly; farther ones bow out to the right so the line
  // doesn't run through the modules in between.
  if (Math.abs(to.y - from.y) > ROW_GAP) return { source: "right", target: "right" };
  return to.y > from.y ? { source: "bottom", target: "top" } : { source: "top", target: "bottom" };
}

/** Edge stroke width from weight (1–5 px, log-scaled to the heaviest edge). */
export function strokeWidth(weight: number, maxWeight: number): number {
  if (maxWeight <= 1) return 1.5;
  return 1 + (4 * Math.log(weight)) / Math.log(maxWeight);
}
