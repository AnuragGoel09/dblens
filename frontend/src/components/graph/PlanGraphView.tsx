import { useCallback, useMemo, useState } from "react";
import {
  Background,
  Controls,
  MarkerType,
  MiniMap,
  ReactFlow,
  type Edge,
} from "@xyflow/react";
import "@xyflow/react/dist/style.css";
import type { Finding, NodeStats, PlanNode } from "../../api/plans";
import { buildPlanGraph, type Heat } from "../../lib/planGraph";
import { themeColor, useTheme } from "../../lib/theme";
import { formatNumber } from "../../lib/format";
import PlanNodeCard, { type PlanFlowNode } from "./PlanNodeCard";

/** Above this many nodes the graph is not drawn; the plan structure list stays available. */
export const MAX_GRAPH_NODES = 1500;

// Defined outside the component so React Flow doesn't see a new object on every render.
const nodeTypes = { plan: PlanNodeCard };

// React Flow draws edges, the background and the minimap itself, so their colours are read from the theme
// tokens at render time rather than set with classes.
const MINIMAP_TOKENS: Record<Heat, string> = {
  high: "--c-crit",
  medium: "--c-warn",
  low: "--c-line-strong",
  none: "--c-line",
};

export interface PlanGraphViewProps {
  root: PlanNode;
  nodeStats?: Record<string, NodeStats>;
  findings?: Finding[];
  selectedId?: string;
  onSelect: (id: string) => void;
  className?: string;
}

/**
 * Interactive execution-plan graph: zoom, pan, minimap, collapsible subtrees, click to inspect.
 * Edges point from each operation to the one that consumes its rows; thickness grows with rows.
 */
export default function PlanGraphView({ root, nodeStats, findings, selectedId, onSelect, className = "" }: PlanGraphViewProps) {
  const [collapsed, setCollapsed] = useState<ReadonlySet<string>>(() => new Set());

  const toggle = useCallback((id: string) => {
    setCollapsed((prev) => {
      const next = new Set(prev);
      if (next.has(id)) next.delete(id);
      else next.add(id);
      return next;
    });
  }, []);

  const totalNodes = useMemo(() => countNodes(root), [root]);
  const theme = useTheme();
  const colors = useMemo(
    () => ({
      theme,
      edge: themeColor("--c-graph-edge"),
      label: themeColor("--c-fg-3"),
      labelBg: themeColor("--c-canvas"),
      dot: themeColor("--c-graph-dot"),
      mask: themeColor("--c-graph-mask"),
      minimapBg: themeColor("--c-surface"),
      heat: Object.fromEntries(Object.entries(MINIMAP_TOKENS).map(([k, v]) => [k, themeColor(v)])) as Record<Heat, string>,
    }),
    [theme],
  );

  const { nodes, edges } = useMemo(() => {
    if (totalNodes > MAX_GRAPH_NODES) return { nodes: [] as PlanFlowNode[], edges: [] as Edge[] };
    const graph = buildPlanGraph(root, { nodeStats, findings, collapsed });
    const flowNodes: PlanFlowNode[] = graph.nodes.map((n) => ({
      ...n,
      selected: n.id === selectedId,
      data: { ...n.data, onToggleCollapse: toggle },
    }));
    const flowEdges: Edge[] = graph.edges.map((e) => ({
      id: e.id,
      source: e.source,
      target: e.target,
      type: "smoothstep",
      // Rows flow from the child (target) up into the parent (source).
      markerStart: { type: MarkerType.ArrowClosed, width: 14, height: 14, color: colors.edge },
      style: { strokeWidth: e.strokeWidth, stroke: colors.edge },
      label: e.rows !== undefined ? `${e.rowsEstimated ? "~" : ""}${formatNumber(e.rows, 0)} rows` : undefined,
      labelStyle: { fill: colors.label, fontSize: 10 },
      labelBgStyle: { fill: colors.labelBg },
      labelBgPadding: [4, 2] as [number, number],
    }));
    return { nodes: flowNodes, edges: flowEdges };
  }, [root, nodeStats, findings, collapsed, selectedId, toggle, totalNodes, colors]);

  if (totalNodes > MAX_GRAPH_NODES) {
    return (
      <div className={`card flex items-center justify-center p-8 text-center text-sm text-fg-3 ${className}`}>
        This plan has {formatNumber(totalNodes)} operations, too many to draw as a graph. Use the plan structure list below.
      </div>
    );
  }

  return (
    <div className={`overflow-hidden rounded-2xl border border-line bg-canvas ${className}`} data-testid="plan-graph">
      <ReactFlow
        nodes={nodes}
        edges={edges}
        nodeTypes={nodeTypes}
        onNodeClick={(_, node) => onSelect(node.id)}
        nodesDraggable={false}
        nodesConnectable={false}
        edgesFocusable={false}
        fitView
        fitViewOptions={{ padding: 0.15, maxZoom: 1.1 }}
        minZoom={0.05}
        maxZoom={2}
        onlyRenderVisibleElements={nodes.length > 200}
        colorMode={colors.theme}
      >
        <Background gap={24} color={colors.dot} />
        <Controls showInteractive={false} />
        <MiniMap
          pannable
          zoomable
          nodeColor={(n) => colors.heat[(n as PlanFlowNode).data.heat]}
          maskColor={colors.mask}
          style={{ background: colors.minimapBg }}
        />
      </ReactFlow>
    </div>
  );
}

function countNodes(node: PlanNode): number {
  return 1 + node.children.reduce((sum, c) => sum + countNodes(c), 0);
}
