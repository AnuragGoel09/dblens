import { memo } from "react";
import { Handle, Position, type Node, type NodeProps } from "@xyflow/react";
import { ChevronDown, ChevronRight } from "lucide-react";
import type { Heat, PlanNodeData } from "../../lib/planGraph";
import { formatMs, formatNumber } from "../../lib/format";
import SeverityBadge from "../SeverityBadge";

export type PlanFlowNodeData = PlanNodeData & { onToggleCollapse?: (id: string) => void };
export type PlanFlowNode = Node<PlanFlowNodeData, "plan">;

const HEAT_STYLES: Record<Heat, string> = {
  high: "border-rose-400/60 bg-rose-500/10",
  medium: "border-amber-400/50 bg-amber-400/10",
  low: "border-white/12 bg-navy-900",
  none: "border-white/12 bg-navy-900",
};

const HEAT_BAR: Record<Heat, string> = {
  high: "bg-rose-400",
  medium: "bg-amber-400",
  low: "bg-sky-400/70",
  none: "bg-transparent",
};

/** One plan operation in the graph. Shows only values present in the plan. */
function PlanNodeCard({ id, data, selected }: NodeProps<PlanFlowNode>) {
  const { node } = data;
  const target = [node.indexName && `using ${node.indexName}`, node.relationName && `on ${node.relationName}`]
    .filter(Boolean)
    .join(" ");
  const sharePct = data.share !== undefined ? Math.round(data.share * 100) : undefined;

  return (
    <div
      className={`w-[240px] rounded-xl border px-3 py-2 text-left font-sans shadow-lg shadow-black/20 transition ${HEAT_STYLES[data.heat]} ${selected ? "ring-2 ring-accent-purple" : ""}`}
      data-testid={`graph-node-${id}`}
    >
      {node.depth > 0 && <Handle type="target" position={Position.Top} isConnectable={false} className="bg-slate-500!" />}

      <div className="flex items-start justify-between gap-2">
        <span className="truncate text-sm font-semibold text-slate-100" title={node.nodeType}>
          {node.nodeType}
        </span>
        {data.severity && <SeverityBadge severity={data.severity} />}
      </div>
      {(target || node.subplanName) && (
        <p className="truncate text-xs text-violet-300" title={target || node.subplanName}>
          {target || node.subplanName}
        </p>
      )}

      <div className="mt-1.5 flex flex-wrap gap-x-2 text-[11px] text-slate-400">
        {data.timeMs !== undefined && <span className="text-sky-300">{formatMs(data.timeMs)}</span>}
        {sharePct !== undefined && (
          <span title={data.shareKind === "cost" ? "Share of the planner's total cost" : "Share of execution time spent in this node itself"}>
            {data.shareKind === "cost" ? "cost" : "self"} {sharePct}%
          </span>
        )}
        <span>
          rows {formatNumber(data.actualRows) ?? "n/a"}
          {data.estimatedRows !== undefined && <span className="text-slate-500"> / est {formatNumber(data.estimatedRows)}</span>}
        </span>
      </div>

      {sharePct !== undefined && (
        <div className="mt-1.5 h-1 overflow-hidden rounded-full bg-white/5" aria-hidden="true">
          <div className={`h-full ${HEAT_BAR[data.heat]}`} style={{ width: `${Math.max(2, sharePct)}%` }} />
        </div>
      )}

      {node.children.length > 0 && data.onToggleCollapse && (
        <button
          type="button"
          className="nodrag mt-1.5 inline-flex items-center gap-1 text-[11px] text-slate-400 hover:text-slate-200"
          onClick={(e) => {
            e.stopPropagation();
            data.onToggleCollapse?.(id);
          }}
          aria-label={data.collapsed ? `Expand ${data.hiddenCount} hidden operations` : "Collapse child operations"}
        >
          {data.collapsed ? <ChevronRight className="h-3 w-3" /> : <ChevronDown className="h-3 w-3" />}
          {data.collapsed ? `Expand (+${data.hiddenCount})` : "Collapse"}
        </button>
      )}

      {node.children.length > 0 && !data.collapsed && (
        <Handle type="source" position={Position.Bottom} isConnectable={false} className="bg-slate-500!" />
      )}
    </div>
  );
}

export default memo(PlanNodeCard);
