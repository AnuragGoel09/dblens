import type { PlanNode } from "../api/plans";
import { formatMs, formatNumber, totalRows } from "../lib/format";

/**
 * Indented view of the plan structure with each node's key numbers. A stand-in until the
 * interactive graph (PR 4); it shows only values present in the input.
 */
export default function PlanTree({ root }: { root: PlanNode }) {
  return (
    <ul className="space-y-1 font-mono text-xs" aria-label="Plan nodes">
      <PlanTreeItem node={root} />
    </ul>
  );
}

function PlanTreeItem({ node }: { node: PlanNode }) {
  const { estimates, actuals } = node;
  const actualTotal = totalRows(actuals?.rows, actuals?.loops);
  const timeAllLoops =
    actuals?.totalTimeMs !== undefined && actuals.loops !== undefined
      ? actuals.totalTimeMs * actuals.loops
      : undefined;
  const target = [node.relationName, node.indexName && `using ${node.indexName}`].filter(Boolean).join(" ");
  const spilled = (node.buffers?.tempWritten ?? 0) > 0 || node.details["Sort Space Type"] === "Disk";

  return (
    <li>
      <div
        className="flex flex-wrap items-baseline gap-x-3 gap-y-1 rounded-lg px-2 py-1.5 hover:bg-white/5"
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
        {estimates.totalCost !== undefined && (
          <span className="text-slate-500">cost {formatNumber(estimates.totalCost)}</span>
        )}
        {spilled && (
          <span className="rounded bg-amber-400/15 px-1.5 text-amber-300">spilled to disk</span>
        )}
      </div>
      {node.children.length > 0 && (
        <ul className="space-y-1">
          {node.children.map((child) => (
            <PlanTreeItem key={child.id} node={child} />
          ))}
        </ul>
      )}
    </li>
  );
}
