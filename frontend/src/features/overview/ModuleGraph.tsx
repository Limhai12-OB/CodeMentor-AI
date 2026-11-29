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
import { useMemo } from "react";
import { cn } from "@/lib/utils";
import type { ModuleGraphView, ModuleNodeView } from "./api";
import { LAYER_LABEL, layout, strokeWidth } from "./layout";

type ModuleData = { module: ModuleNodeView; width: number; onOpen: (m: ModuleNodeView) => void };
type ModuleFlowNode = Node<ModuleData, "module">;

/** A module box: label, layer and file count; Enter/click opens its files. */
function ModuleBox({ data, selected }: NodeProps<ModuleFlowNode>) {
  const m = data.module;
  return (
    <button
      type="button"
      onClick={() => data.onOpen(m)}
      style={{ width: data.width }}
      className={cn(
        "rounded-lg border bg-surface-1 px-3 py-2 text-left text-xs shadow-sm",
        selected ? "border-primary ring-1 ring-primary" : "border-border-strong",
      )}
    >
      <Handle type="target" position={Position.Left} className="!opacity-0" isConnectable={false} />
      <span className="block truncate font-medium text-foreground">{m.label}</span>{" "}
      <span className="block text-foreground-secondary">
        {LAYER_LABEL[m.layer] ?? m.layer} · {m.fileCount} file{m.fileCount === 1 ? "" : "s"}
      </span>
      <span className="sr-only">, used by {m.fanIn} modules. Show files</span>
      <Handle
        type="source"
        position={Position.Right}
        className="!opacity-0"
        isConnectable={false}
      />
    </button>
  );
}

const NODE_TYPES = { module: ModuleBox };

/**
 * Read-only module graph (SCREEN_SPECIFICATION S3 Architecture → Graph): layered layout, node width
 * by files, edge width by dependency count; zoom and pan. The Layers view is the accessible list
 * alternative with the same data.
 */
export default function ModuleGraph({
  graph,
  onOpen,
}: {
  graph: ModuleGraphView;
  onOpen: (m: ModuleNodeView) => void;
}) {
  const { nodes, edges } = useMemo(() => {
    const placed = layout(graph);
    const maxWeight = Math.max(1, ...graph.edges.map((e) => e.weight));
    const flowNodes: ModuleFlowNode[] = placed.map((p) => ({
      id: p.node.id,
      type: "module",
      position: { x: p.x, y: p.y },
      data: { module: p.node, width: p.width, onOpen },
    }));
    const flowEdges: Edge[] = graph.edges.map((e) => ({
      id: `${e.from}->${e.to}`,
      source: e.from,
      target: e.to,
      label: String(e.weight),
      markerEnd: { type: MarkerType.ArrowClosed },
      style: { strokeWidth: strokeWidth(e.weight, maxWeight) },
      ariaLabel: `${e.weight} dependencies`,
    }));
    return { nodes: flowNodes, edges: flowEdges };
  }, [graph, onOpen]);

  return (
    <div className="h-[360px] w-full rounded-lg border border-border" data-testid="module-graph">
      <ReactFlow
        nodes={nodes}
        edges={edges}
        nodeTypes={NODE_TYPES}
        nodesDraggable={false}
        nodesConnectable={false}
        elementsSelectable
        fitView
        minZoom={0.3}
        maxZoom={2}
        proOptions={{ hideAttribution: true }}
      >
        <Background />
        <Controls showInteractive={false} />
      </ReactFlow>
    </div>
  );
}
