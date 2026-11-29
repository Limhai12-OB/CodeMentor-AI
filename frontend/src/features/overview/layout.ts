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

export const COLUMN_GAP = 240;
export const ROW_GAP = 90;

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
 * Deterministic layered layout: one column per non-empty layer, nodes stacked and vertically
 * centred; node width grows with file count so bigger modules stand out.
 */
export function layout(graph: ModuleGraphView): PlacedNode[] {
  const columns = layerColumns(graph.nodes);
  const tallest = Math.max(1, ...columns.map((c) => c.nodes.length));
  return columns.flatMap((column, ci) =>
    column.nodes.map((node, ri) => ({
      node,
      x: ci * COLUMN_GAP,
      y: (ri + (tallest - column.nodes.length) / 2) * ROW_GAP,
      width: Math.min(200, 120 + node.fileCount * 4),
    })),
  );
}

/** Edge stroke width from weight (1–5 px, log-scaled to the heaviest edge). */
export function strokeWidth(weight: number, maxWeight: number): number {
  if (maxWeight <= 1) return 1.5;
  return 1 + (4 * Math.log(weight)) / Math.log(maxWeight);
}
