"use client";

import "@xyflow/react/style.css";
import {
  Background,
  Controls,
  Handle,
  MarkerType,
  Position,
  ReactFlow,
  type Edge,
  type Node,
  type NodeProps,
} from "@xyflow/react";
import { createContext, useContext, useMemo, useState, type CSSProperties } from "react";
import { cn } from "@/lib/utils";
import type { ModuleGraphView, ModuleNodeView } from "./api";
import {
  LAYER_LABEL,
  NODE_HEIGHT,
  NODE_WIDTH,
  columnHeaders,
  edgeSides,
  layout,
  strokeWidth,
  type Side,
} from "./layout";

/** One accent per kind of layer, so columns read as groups at a glance. */
const LAYER_ACCENT: Record<string, string> = {
  CONTROLLER: "var(--cm-info)",
  PAGE: "var(--cm-info)",
  API: "var(--cm-info)",
  COMPONENT: "var(--cm-ai)",
  HOOK: "var(--cm-ai)",
  SERVICE: "var(--cm-primary)",
  REPOSITORY: "var(--cm-success)",
  ENTITY: "var(--cm-success)",
  LIB: "var(--cm-warning)",
  CONFIG: "var(--cm-warning)",
};
const accent = (layer: string) => LAYER_ACCENT[layer] ?? "var(--cm-foreground-muted)";

const USES = "var(--cm-primary)";
const USED_BY = "var(--cm-info)";

type ModuleData = { module: ModuleNodeView; onOpen: (m: ModuleNodeView) => void };

/**
 * The highlighted module, shared through context rather than node data: changing node data on
 * hover rebuilds React Flow's nodes mid-click, and the click is lost.
 */
const Highlight = createContext<{
  active: string | null;
  connected: Set<string> | null;
  setActive: (id: string | null) => void;
}>({ active: null, connected: null, setActive: () => {} });
type ModuleFlowNode = Node<ModuleData, "module">;
type HeaderFlowNode = Node<{ layer: string; count: number }, "header">;

const SIDES: { side: Side; position: Position }[] = [
  { side: "left", position: Position.Left },
  { side: "right", position: Position.Right },
  { side: "top", position: Position.Top },
  { side: "bottom", position: Position.Bottom },
];

/** A module box: label, file count, layer accent; Enter/click opens its files. */
function ModuleBox({ data }: NodeProps<ModuleFlowNode>) {
  const m = data.module;
  const { active, connected, setActive } = useContext(Highlight);
  const isActive = active === m.id;
  const dimmed = connected !== null && !connected.has(m.id);
  return (
    <button
      type="button"
      onClick={() => data.onOpen(m)}
      onMouseEnter={() => setActive(m.id)}
      onMouseLeave={() => setActive(null)}
      onFocus={() => setActive(m.id)}
      onBlur={() => setActive(null)}
      style={{ width: NODE_WIDTH, height: NODE_HEIGHT, borderLeftColor: accent(m.layer) }}
      className={cn(
        "flex flex-col justify-center rounded-lg border border-l-4 bg-surface-1 px-3 text-left text-xs shadow-card transition-[opacity,border-color]",
        isActive ? "border-primary ring-2 ring-primary/40" : "border-border-strong",
        dimmed && "opacity-35",
      )}
    >
      {SIDES.map(({ side, position }) => (
        <Handle
          key={`t-${side}`}
          id={`t-${side}`}
          type="target"
          position={position}
          className="!opacity-0"
          isConnectable={false}
        />
      ))}
      <span className="block truncate text-sm font-medium text-foreground">{m.label}</span>
      <span className="block truncate text-foreground-secondary">
        {m.fileCount} file{m.fileCount === 1 ? "" : "s"}
        {m.fanIn > 0 ? ` · used by ${m.fanIn}` : ""}
      </span>
      <span className="sr-only">
        , {LAYER_LABEL[m.layer] ?? m.layer}, used by {m.fanIn} modules. Show files
      </span>
      {SIDES.map(({ side, position }) => (
        <Handle
          key={`s-${side}`}
          id={`s-${side}`}
          type="source"
          position={position}
          className="!opacity-0"
          isConnectable={false}
        />
      ))}
    </button>
  );
}

/** Column header: the layer name and how many modules it has. Not interactive. */
function ColumnHeader({ data }: NodeProps<HeaderFlowNode>) {
  return (
    <div
      aria-hidden="true"
      style={{ width: NODE_WIDTH }}
      className="flex items-center gap-2 text-xs font-semibold tracking-wide text-foreground-secondary uppercase"
    >
      <span className="size-2 rounded-full" style={{ background: accent(data.layer) }} />
      {LAYER_LABEL[data.layer] ?? data.layer}
      <span className="font-normal text-foreground-muted">{data.count}</span>
    </div>
  );
}

const NODE_TYPES = { module: ModuleBox, header: ColumnHeader };

/**
 * Read-only module graph (SCREEN_SPECIFICATION S3 Architecture → Graph): one column per layer
 * with a header, edges attached on the sides that face each other. Quiet by default; hovering or
 * focusing a module highlights what it uses and what uses it, with dependency counts, and fades
 * the rest. The Layers view is the accessible list alternative with the same data.
 */
export default function ModuleGraph({
  graph,
  onOpen,
}: {
  graph: ModuleGraphView;
  onOpen: (m: ModuleNodeView) => void;
}) {
  const [active, setActive] = useState<string | null>(null);

  const placed = useMemo(() => layout(graph), [graph]);
  const byId = useMemo(() => new Map(placed.map((p) => [p.node.id, p])), [placed]);
  const links = useMemo(
    () => graph.edges.filter((e) => e.from !== e.to && byId.has(e.from) && byId.has(e.to)),
    [graph, byId],
  );
  const connected = useMemo(() => {
    if (!active) return null;
    const ids = new Set([active]);
    for (const e of links) {
      if (e.from === active) ids.add(e.to);
      if (e.to === active) ids.add(e.from);
    }
    return ids;
  }, [active, links]);

  const nodes = useMemo<(ModuleFlowNode | HeaderFlowNode)[]>(() => {
    const headers: HeaderFlowNode[] = columnHeaders(graph).map((h) => ({
      id: `header-${h.layer}`,
      type: "header",
      position: { x: h.x, y: -40 },
      data: { layer: h.layer, count: h.count },
      selectable: false,
      focusable: false,
      draggable: false,
    }));
    const modules: ModuleFlowNode[] = placed.map((p) => ({
      id: p.node.id,
      type: "module",
      position: { x: p.x, y: p.y },
      data: { module: p.node, onOpen },
    }));
    return [...headers, ...modules];
  }, [graph, placed, onOpen]);
  const highlight = useMemo(() => ({ active, connected, setActive }), [active, connected]);

  const edges = useMemo<Edge[]>(() => {
    const maxWeight = Math.max(1, ...links.map((e) => e.weight));
    let bows = 0; // same-column edges routed out to the right, each a little farther out
    return links.map((e) => {
      const sides = edgeSides(byId.get(e.from)!, byId.get(e.to)!);
      const bow = sides.source === "right" && sides.target === "right";
      const outgoing = active !== null && e.from === active;
      const incoming = active !== null && e.to === active;
      const lit = outgoing || incoming;
      const color = outgoing ? USES : incoming ? USED_BY : "var(--cm-border-strong)";
      const width = lit ? Math.min(3.5, strokeWidth(e.weight, maxWeight) + 0.5) : 1.25;
      return {
        id: `${e.from}->${e.to}`,
        source: e.from,
        target: e.to,
        sourceHandle: `s-${sides.source}`,
        targetHandle: `t-${sides.target}`,
        type: bow ? "smoothstep" : "default",
        ...(bow ? { pathOptions: { offset: 14 + 6 * (bows++ % 8), borderRadius: 8 } } : {}),
        // Counts only on the highlighted module's edges: all of them at once overlap.
        label: lit ? String(e.weight) : undefined,
        labelStyle: { fill: color, fontSize: 11, fontWeight: 600 },
        labelBgStyle: { fill: "var(--cm-surface-1)" },
        labelBgPadding: [4, 2] as [number, number],
        labelBgBorderRadius: 4,
        // Markers scale with the stroke width: keep the arrowhead the same size on thick lines.
        markerEnd: { type: MarkerType.ArrowClosed, color, width: 14 / width, height: 14 / width },
        // Lines are read-only: below the boxes and ignoring the mouse, so they never catch a click
        // meant for a module.
        focusable: false,
        selectable: false,
        interactionWidth: 0,
        style: {
          stroke: color,
          strokeWidth: width,
          opacity: active === null ? 0.7 : lit ? 1 : 0.12,
        },
        ariaLabel: `${e.weight} dependencies`,
      };
    });
  }, [links, byId, active]);

  return (
    <Highlight.Provider value={highlight}>
      <div className="flex flex-col gap-2">
        <div
          className="h-[480px] w-full overflow-hidden rounded-lg border border-border"
          data-testid="module-graph"
        >
          <ReactFlow
            nodes={nodes}
            edges={edges}
            nodeTypes={NODE_TYPES}
            nodesDraggable={false}
            nodesConnectable={false}
            elementsSelectable
            onPaneClick={() => setActive(null)}
            fitView
            // Fit, but never so small that module names can't be read; pan to see the rest.
            fitViewOptions={{ padding: 0.08, minZoom: 0.6, maxZoom: 1.1 }}
            minZoom={0.3}
            maxZoom={2}
            proOptions={{ hideAttribution: true }}
            style={{ "--xy-background-color": "var(--cm-background)" } as CSSProperties}
            className="[&_.react-flow\_\_edges]:pointer-events-none"
          >
            <Background color="var(--cm-border)" gap={20} />
            <Controls showInteractive={false} position="bottom-right" />
          </ReactFlow>
        </div>
        <p className="flex flex-wrap items-center gap-x-4 gap-y-1 text-xs text-foreground-secondary">
          <span>Hover or focus a module to trace it:</span>
          <span className="inline-flex items-center gap-1.5">
            <span className="h-0.5 w-5 rounded" style={{ background: USES }} aria-hidden="true" />
            what it uses
          </span>
          <span className="inline-flex items-center gap-1.5">
            <span
              className="h-0.5 w-5 rounded"
              style={{ background: USED_BY }}
              aria-hidden="true"
            />
            what uses it
          </span>
        </p>
      </div>
    </Highlight.Provider>
  );
}
