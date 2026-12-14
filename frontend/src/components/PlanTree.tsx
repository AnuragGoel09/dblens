import type { NodeStats, PlanNode, Severity } from "../api/plans";
import { formatMs, formatNumber, totalRows } from "../lib/format";
import SeverityBadge from "./SeverityBadge";

/**
 * Indented view of the plan structure with each node's key numbers, its share of execution time and
 * the severity of any findings about it. A stand-in until the interactive graph (PR 4); it shows only
 * values present in the input.
 */
export default function PlanTree({ root, nodeStats = {}, nodeSeverity = {} }: {
  root: PlanNode;
  nodeStats?: Record<string, NodeStats>;
  nodeSeverity?: Record<string, Severity>;
}) {
  return (
    <ul className="space-y-1 font-mono text-xs" aria-label="Plan nodes">
      <PlanTreeItem node={root} nodeStats={nodeStats} nodeSeverity={nodeSeverity} />
    </ul>
  );
}

const HIGHLIGHT: Record<Severity, string> = {
  CRITICAL: "bg-rose-500/10 ring-1 ring-rose-400/30",
  WARNING: "bg-amber-400/5 ring-1 ring-amber-400/25",
  INFO: "",
};

function PlanTreeItem({ node, nodeStats, nodeSeverity }: {
  node: PlanNode;
  nodeStats: Record<string, NodeStats>;
  nodeSeverity: Record<string, Severity>;
}) {
  const { estimates, actuals } = node;
  const stats = nodeStats[node.id];
  const severity = nodeSeverity[node.id];
  const actualTotal = totalRows(actuals?.rows, actuals?.loops);
  const timeAllLoops = stats?.inclusiveTimeMs;
  const share = stats?.timingPrecise ? stats.selfTimeShare : undefined;
  const target = [node.relationName, node.indexName && `using ${node.indexName}`].filter(Boolean).join(" ");
  const spilled = (node.buffers?.tempWritten ?? 0) > 0 || node.details["Sort Space Type"] === "Disk";

  return (
    <li>
      <div
        className={`flex flex-wrap items-baseline gap-x-3 gap-y-1 rounded-lg px-2 py-1.5 hover:bg-white/5 ${severity ? HIGHLIGHT[severity] : ""}`}
        style={{ paddingLeft: `${node.depth * 1.25 + 0.5}rem` }}
        data-testid={`plan-node-${node.id}`}
      >
        <span className="font-semibold text-slate-100">
          {node.depth > 0 && <span className="mr-1 text-slate-600" aria-hidden="true">└</span>}
          {node.nodeType}
        </span>
        {target && <span className="text-violet-300">{target}</span>}
        {node.subplanName && <span className="text-slate-500">{node.subplanName}</span>}
        <span className="text-slate-500">
          est. rows {formatNumber(estimates.planRows) ?? "n/a"}
          {" · "}
          actual rows {formatNumber(actualTotal) ?? "n/a"}
          {actuals?.loops !== undefined && actuals.loops > 1 && ` (${actuals.loops} loops)`}
        </span>
        {timeAllLoops !== undefined && <span className="text-sky-300">{formatMs(timeAllLoops)}</span>}
        {share !== undefined && share >= 0.05 && (
          <span className="text-slate-400" title="Share of execution time spent in this node itself">
            self {Math.round(share * 100)}%
          </span>
        )}
        {estimates.totalCost !== undefined && (
          <span className="text-slate-500">cost {formatNumber(estimates.totalCost)}</span>
        )}
        {spilled && <span className="rounded bg-amber-400/15 px-1.5 text-amber-300">spilled to disk</span>}
        {severity && <SeverityBadge severity={severity} />}
      </div>
      {node.children.length > 0 && (
        <ul className="space-y-1">
          {node.children.map((child) => (
            <PlanTreeItem key={child.id} node={child} nodeStats={nodeStats} nodeSeverity={nodeSeverity} />
          ))}
        </ul>
      )}
    </li>
  );
}
