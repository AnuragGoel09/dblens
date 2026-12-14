import type { ReactNode } from "react";
import { MousePointerClick } from "lucide-react";
import type { Finding, NodeStats, PlanNode } from "../api/plans";
import { formatMs, formatNumber, totalRows } from "../lib/format";
import { describeNode } from "../lib/plan";
import SeverityBadge from "./SeverityBadge";
import ExplainAction from "./ExplainAction";

const NA = <span className="text-slate-600">not available</span>;

/** Everything known about one plan operation. Missing values say so instead of showing zero. */
export default function NodeDetailPanel({ node, stats, findings = [], className = "", planInput, nodeLabels }: {
  node?: PlanNode;
  stats?: NodeStats;
  findings?: Finding[];
  className?: string;
  /** Original plan text; enables the optional "Explain with AI" action. */
  planInput?: string;
  nodeLabels?: Record<string, string>;
}) {
  if (!node) {
    return (
      <aside className={`card flex flex-col items-center justify-center gap-2 p-6 text-center text-sm text-slate-500 ${className}`}>
        <MousePointerClick className="h-5 w-5" aria-hidden="true" />
        Select an operation in the graph to inspect it.
      </aside>
    );
  }

  const { estimates, actuals, buffers } = node;
  const nodeFindings = findings.filter((f) => f.nodeIds.includes(node.id));
  const detailEntries = Object.entries(node.details);

  return (
    <aside className={`card space-y-4 overflow-y-auto p-4 text-sm ${className}`} aria-label="Selected operation" data-testid="node-detail">
      <div>
        <h2 className="font-semibold text-white">{describeNode(node)}</h2>
        <p className="text-xs text-slate-500">
          {node.id}
          {node.parentRelationship && ` · ${node.parentRelationship}`}
          {node.subplanName && ` · ${node.subplanName}`}
          {node.joinType && ` · ${node.joinType} join`}
          {node.strategy && ` · ${node.strategy}`}
        </p>
      </div>

      {planInput !== undefined && (
        <ExplainAction
          key={node.id}
          compact
          planInput={planInput}
          scope={{ type: "NODE", nodeId: node.id }}
          label="Explain this operation with AI"
          nodeLabels={nodeLabels}
        />
      )}

      {nodeFindings.length > 0 && (
        <ul className="space-y-1.5">
          {nodeFindings.map((f, i) => (
            <li key={i} className="flex items-start gap-2">
              <SeverityBadge severity={f.severity} />
              <span className="text-slate-200">{f.title}</span>
            </li>
          ))}
        </ul>
      )}

      <Section title="Rows">
        <Row label="Estimated (per loop)">{formatNumber(estimates.planRows) ?? NA}</Row>
        <Row label="Actual (per loop)">{formatNumber(actuals?.rows) ?? NA}</Row>
        <Row label="Loops">{formatNumber(actuals?.loops) ?? NA}</Row>
        <Row label="Actual (all loops)">{formatNumber(totalRows(actuals?.rows, actuals?.loops)) ?? NA}</Row>
        {node.details["Rows Removed by Filter"] !== undefined && (
          <Row label="Removed by filter (per loop)">{formatNumber(Number(node.details["Rows Removed by Filter"]))}</Row>
        )}
      </Section>

      <Section title="Time">
        <Row label="Startup (per loop)">{formatMs(actuals?.startupTimeMs) ?? NA}</Row>
        <Row label="Total (per loop)">{formatMs(actuals?.totalTimeMs) ?? NA}</Row>
        <Row label="Including children">{formatMs(stats?.inclusiveTimeMs) ?? NA}</Row>
        <Row label="This node only">
          {stats?.selfTimeMs !== undefined ? (
            <>
              {formatMs(stats.selfTimeMs)}
              {stats.selfTimeShare !== undefined && ` (${Math.round(stats.selfTimeShare * 100)}%)`}
            </>
          ) : (
            NA
          )}
        </Row>
        {stats && stats.inclusiveTimeMs !== undefined && !stats.timingPrecise && (
          <p className="text-xs text-amber-300/80">
            Approximate: PostgreSQL rounds per-loop times to 0.001 ms, which is large relative to this node's time.
          </p>
        )}
      </Section>

      <Section title="Cost (planner units)">
        <Row label="Startup">{formatNumber(estimates.startupCost) ?? NA}</Row>
        <Row label="Total">{formatNumber(estimates.totalCost) ?? NA}</Row>
        <Row label="Row width (bytes)">{formatNumber(estimates.planWidth) ?? NA}</Row>
      </Section>

      <Section title="Buffers (8 kB blocks, including children)">
        {buffers ? (
          <>
            <Row label="Shared hit">{formatNumber(buffers.sharedHit) ?? NA}</Row>
            <Row label="Shared read">{formatNumber(buffers.sharedRead) ?? NA}</Row>
            {(buffers.sharedDirtied ?? 0) > 0 && <Row label="Shared dirtied">{formatNumber(buffers.sharedDirtied)}</Row>}
            {(buffers.sharedWritten ?? 0) > 0 && <Row label="Shared written">{formatNumber(buffers.sharedWritten)}</Row>}
            <Row label="Temp read">{formatNumber(buffers.tempRead) ?? NA}</Row>
            <Row label="Temp written">{formatNumber(buffers.tempWritten) ?? NA}</Row>
          </>
        ) : (
          <p className="text-xs text-slate-500">Not captured. Add BUFFERS to EXPLAIN.</p>
        )}
      </Section>

      {detailEntries.length > 0 && (
        <Section title="PostgreSQL details">
          {detailEntries.map(([key, value]) => (
            <Row key={key} label={key}>
              <span className="break-all font-mono text-xs">{formatDetail(value)}</span>
            </Row>
          ))}
        </Section>
      )}
    </aside>
  );
}

function Section({ title, children }: { title: string; children: ReactNode }) {
  return (
    <section>
      <h3 className="mb-1.5 text-xs font-medium uppercase tracking-wide text-slate-500">{title}</h3>
      <dl className="grid grid-cols-[minmax(0,1fr)_auto] gap-x-3 gap-y-1">{children}</dl>
    </section>
  );
}

function Row({ label, children }: { label: string; children: ReactNode }) {
  return (
    <>
      <dt className="text-slate-400">{label}</dt>
      <dd className="text-right text-slate-100">{children}</dd>
    </>
  );
}

function formatDetail(value: unknown): string {
  if (typeof value === "number") return formatNumber(value, 3) ?? String(value);
  if (typeof value === "string") return value;
  if (typeof value === "boolean") return value ? "yes" : "no";
  if (Array.isArray(value) && value.every((v) => typeof v === "string")) return value.join(", ");
  return JSON.stringify(value);
}
