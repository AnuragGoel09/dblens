import type { Finding, NodeStats, PlanNode, Severity } from "../api/plans";
import { DEFAULT_LAYOUT, layoutTree, type LayoutInput, type LayoutOptions } from "./planLayout";
import { describeNode, severityByNode } from "./plan";
import { totalRows } from "./format";

/** How much of the query's work a node accounts for, used for its colour. */
export type Heat = "high" | "medium" | "low" | "none";

export interface PlanNodeData {
  node: PlanNode;
  label: string;
  /** Time across all loops, when timed. */
  timeMs?: number;
  /** Share (0–1) used for the colour: self time if reliable, otherwise self cost for estimate-only plans. */
  share?: number;
  shareKind?: "time" | "cost";
  heat: Heat;
  severity?: Severity;
  findingCount: number;
  estimatedRows?: number;
  actualRows?: number;
  /** Descendants hidden because this node is collapsed. */
  hiddenCount: number;
  collapsed: boolean;
  [key: string]: unknown;
}

export interface GraphNode {
  id: string;
  type: "plan";
  position: { x: number; y: number };
  data: PlanNodeData;
}

export interface GraphEdge {
  id: string;
  source: string;
  target: string;
  /** Rows flowing from child to parent, for the label and thickness. */
  rows?: number;
  rowsEstimated: boolean;
  strokeWidth: number;
}

export interface PlanGraph {
  nodes: GraphNode[];
  edges: GraphEdge[];
  width: number;
  height: number;
}

export const HEAT_THRESHOLDS = { high: 0.4, medium: 0.15 };

export function heatFor(share: number | undefined): Heat {
  if (share === undefined) return "none";
  if (share >= HEAT_THRESHOLDS.high) return "high";
  if (share >= HEAT_THRESHOLDS.medium) return "medium";
  return "low";
}

/**
 * Builds positioned graph nodes and edges from a plan. Nodes under a collapsed node are left out and
 * counted on it. Heat uses self time when PostgreSQL's timings are reliable, otherwise (estimate-only
 * plans) the node's own share of the planner's total cost.
 */
export function buildPlanGraph(
  root: PlanNode,
  options: {
    nodeStats?: Record<string, NodeStats>;
    findings?: Finding[];
    collapsed?: ReadonlySet<string>;
    layout?: LayoutOptions;
  } = {},
): PlanGraph {
  const { nodeStats = {}, findings = [], collapsed = new Set<string>(), layout = DEFAULT_LAYOUT } = options;
  const severities = severityByNode(findings);
  const findingCounts = countFindings(findings);
  const anyTiming = Object.values(nodeStats).some((s) => s.selfTimeShare !== undefined);
  const rootCost = root.estimates.totalCost;

  const nodes: GraphNode[] = [];
  const edges: GraphEdge[] = [];

  const visible = toLayoutInput(root, collapsed);
  const positions = layoutTree(visible, layout);

  const visit = (node: PlanNode) => {
    const stats = nodeStats[node.id];
    const isCollapsed = collapsed.has(node.id) && node.children.length > 0;
    let share: number | undefined;
    let shareKind: PlanNodeData["shareKind"];
    if (anyTiming) {
      if (stats?.timingPrecise && stats.selfTimeShare !== undefined) {
        share = stats.selfTimeShare;
        shareKind = "time";
      }
    } else {
      share = selfCostShare(node, rootCost);
      shareKind = share === undefined ? undefined : "cost";
    }

    nodes.push({
      id: node.id,
      type: "plan",
      position: positions.get(node.id) ?? { x: 0, y: 0 },
      data: {
        node,
        label: describeNode(node),
        timeMs: stats?.inclusiveTimeMs,
        share,
        shareKind,
        heat: heatFor(share),
        severity: severities[node.id],
        findingCount: findingCounts[node.id] ?? 0,
        estimatedRows: node.estimates.planRows,
        actualRows: totalRows(node.actuals?.rows, node.actuals?.loops),
        hiddenCount: isCollapsed ? countDescendants(node) : 0,
        collapsed: isCollapsed,
      },
    });

    if (isCollapsed) return;
    for (const child of node.children) {
      const actual = totalRows(child.actuals?.rows, child.actuals?.loops);
      const rows = actual ?? child.estimates.planRows;
      edges.push({
        id: `${node.id}-${child.id}`,
        source: node.id,
        target: child.id,
        rows,
        rowsEstimated: actual === undefined && rows !== undefined,
        strokeWidth: edgeWidth(rows),
      });
      visit(child);
    }
  };
  visit(root);

  const xs = nodes.map((n) => n.position.x);
  const ys = nodes.map((n) => n.position.y);
  return {
    nodes,
    edges,
    width: Math.max(...xs) - Math.min(...xs) + layout.nodeWidth,
    height: Math.max(...ys) - Math.min(...ys) + layout.nodeHeight,
  };
}

/** Thicker edges for more rows, on a log scale: 1 px for a handful of rows, up to 6 px for millions. */
export function edgeWidth(rows: number | undefined): number {
  if (rows === undefined || rows <= 0) return 1;
  return Math.min(6, Math.max(1, 1 + Math.log10(rows) * 0.85));
}

/** Node's own cost (total cost minus its non-InitPlan children's) as a share of the root's total cost. */
export function selfCostShare(node: PlanNode, rootCost: number | undefined): number | undefined {
  const cost = node.estimates.totalCost;
  if (cost === undefined || rootCost === undefined || rootCost <= 0) return undefined;
  let childCost = 0;
  for (const child of node.children) {
    if (child.parentRelationship === "InitPlan") continue;
    if (child.estimates.totalCost === undefined) return undefined;
    childCost += child.estimates.totalCost;
  }
  return Math.min(1, Math.max(0, cost - childCost) / rootCost);
}

export function countDescendants(node: PlanNode): number {
  return node.children.reduce((sum, c) => sum + 1 + countDescendants(c), 0);
}

function toLayoutInput(node: PlanNode, collapsed: ReadonlySet<string>): LayoutInput {
  return {
    id: node.id,
    children: collapsed.has(node.id) ? [] : node.children.map((c) => toLayoutInput(c, collapsed)),
  };
}

function countFindings(findings: Finding[]): Record<string, number> {
  const counts: Record<string, number> = {};
  for (const f of findings) for (const id of f.nodeIds) counts[id] = (counts[id] ?? 0) + 1;
  return counts;
}
