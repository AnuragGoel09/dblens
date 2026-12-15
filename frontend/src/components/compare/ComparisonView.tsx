import { useMemo, useState, type ReactNode } from "react";
import { AlertTriangle, ArrowDownRight, ArrowUpRight, CheckCircle2, CircleDot, GitCompare, Minus, MinusCircle, PlusCircle, TriangleAlert } from "lucide-react";
import type { CompareResponse, Direction, FindingRef, MetricChange, NodeChange } from "../../api/compare";
import { allNodes, describeNode } from "../../lib/plan";
import { formatNumber } from "../../lib/format";
import PlanGraphView from "../graph/PlanGraphView";
import SeverityBadge from "../SeverityBadge";
import CompareAiSummary from "./CompareAiSummary";
import ExportBar from "../ExportBar";
import { comparisonReport } from "../../api/report";
import { fileBase } from "../../lib/download";

const VERDICT_STYLE = {
  FASTER: "border-emerald-400/30 bg-emerald-500/10 text-emerald-200",
  SLOWER: "border-rose-400/30 bg-rose-500/10 text-rose-200",
  SIMILAR: "border-white/10 bg-white/5 text-slate-200",
  UNKNOWN: "border-white/10 bg-white/5 text-slate-300",
} as const;

const DIRECTION_STYLE: Record<Direction, string> = {
  IMPROVED: "text-emerald-300",
  REGRESSED: "text-rose-300",
  UNCHANGED: "text-slate-500",
  CHANGED: "text-sky-300",
  UNAVAILABLE: "text-slate-600",
};

/** The result of comparing two plans: verdict, metrics, what changed, findings, both graphs and an optional AI summary. */
export default function ComparisonView({ result, beforeInput, afterInput }: {
  result: CompareResponse;
  beforeInput: string;
  afterInput: string;
}) {
  const { comparison: c } = result;
  const beforeLabels = useMemo(() => labels(result.before.plan), [result.before.plan]);
  const afterLabels = useMemo(() => labels(result.after.plan), [result.after.plan]);

  return (
    <div className="space-y-6" data-testid="comparison">
      <section className={`flex items-start gap-3 rounded-2xl border p-4 ${VERDICT_STYLE[c.verdict]}`} aria-label="Verdict">
        <GitCompare className="mt-0.5 h-5 w-5 shrink-0" aria-hidden="true" />
        <div>
          <p className="text-lg font-medium" data-testid="headline">{c.headline}</p>
          <p className="text-xs opacity-80">Compared by {c.verdictBasis}.</p>
        </div>
      </section>

      <ExportBar
        getMarkdown={(anonymize) => comparisonReport(beforeInput, afterInput, { anonymize })}
        jsonData={{ kind: "comparison", comparison: result }}
        fileBase={fileBase("comparison", "comparison")}
      />

      {c.warnings.length > 0 && (
        <ul className="space-y-1.5" aria-label="Things to keep in mind">
          {c.warnings.map((w) => (
            <li key={w} className="flex items-start gap-2 rounded-lg border border-amber-400/20 bg-amber-400/5 p-2 text-xs text-amber-200">
              <TriangleAlert className="mt-0.5 h-3.5 w-3.5 shrink-0" aria-hidden="true" /> {w}
            </li>
          ))}
        </ul>
      )}

      <div className="grid items-start gap-4 lg:grid-cols-2">
        <section className="card p-4" aria-labelledby="metrics-heading">
          <h2 id="metrics-heading" className="mb-3 text-sm font-medium text-slate-200">Metrics</h2>
          <table className="w-full text-sm">
            <thead>
              <tr className="text-left text-xs uppercase tracking-wide text-slate-500">
                <th className="pb-2 font-medium">Metric</th>
                <th className="pb-2 text-right font-medium">Before</th>
                <th className="pb-2 text-right font-medium">After</th>
                <th className="pb-2 text-right font-medium">Change</th>
              </tr>
            </thead>
            <tbody>
              {c.metrics.map((m) => <MetricRow key={m.key} metric={m} />)}
            </tbody>
          </table>
        </section>

        <section className="card p-4" aria-labelledby="changes-heading">
          <h2 id="changes-heading" className="mb-3 text-sm font-medium text-slate-200">
            What changed in the plan <span className="text-slate-500">({c.nodeChanges.length})</span>
          </h2>
          {c.nodeChanges.length === 0 ? (
            <p className="text-sm text-slate-400">The plans have the same operations with no notable differences.</p>
          ) : (
            <ul className="space-y-2">{c.nodeChanges.map((n, i) => <ChangeItem key={i} change={n} />)}</ul>
          )}
        </section>
      </div>

      <section className="card p-4" aria-labelledby="findings-diff-heading">
        <h2 id="findings-diff-heading" className="mb-3 text-sm font-medium text-slate-200">Findings</h2>
        <div className="grid gap-4 md:grid-cols-3">
          <FindingList title="Resolved" icon={<CheckCircle2 className="h-3.5 w-3.5 text-emerald-400" />} items={c.findings.resolved}
            empty="None" testId="resolved" />
          <FindingList title="New" icon={<AlertTriangle className="h-3.5 w-3.5 text-rose-400" />} items={c.findings.introduced}
            empty="None" testId="introduced" />
          <FindingList title="Still present" icon={<CircleDot className="h-3.5 w-3.5 text-slate-400" />} items={c.findings.persisting}
            empty="None" testId="persisting" />
        </div>
      </section>

      <SideBySideGraphs result={result} />

      <CompareAiSummary before={beforeInput} after={afterInput} beforeLabels={beforeLabels} afterLabels={afterLabels} />
    </div>
  );
}

function labels(root: CompareResponse["before"]["plan"]): Record<string, string> {
  return Object.fromEntries(allNodes(root).map((n) => [n.id, describeNode(n)]));
}

function value(v: number | undefined, unit: string): string {
  if (v === undefined || v === null) return "n/a";
  return unit === "ms" ? `${formatNumber(v)} ms` : formatNumber(v) ?? String(v);
}

function MetricRow({ metric: m }: { metric: MetricChange }) {
  const Arrow = m.direction === "UNAVAILABLE" || m.direction === "UNCHANGED" ? Minus
    : (m.change ?? 0) < 0 ? ArrowDownRight : ArrowUpRight;
  const change = m.change === undefined || m.change === null ? "n/a"
    : m.changePercent !== undefined && m.changePercent !== null ? `${m.changePercent > 0 ? "+" : ""}${formatNumber(m.changePercent)}%`
      : `${m.change > 0 ? "+" : ""}${formatNumber(m.change)}`;
  return (
    <tr className="border-t border-white/5" data-direction={m.direction}>
      <td className="py-1.5 text-slate-300">{m.label}</td>
      <td className="py-1.5 text-right font-mono text-xs text-slate-400">{value(m.before, m.unit)}</td>
      <td className="py-1.5 text-right font-mono text-xs text-slate-200">{value(m.after, m.unit)}</td>
      <td className={`py-1.5 text-right font-mono text-xs ${DIRECTION_STYLE[m.direction]}`}>
        <span className="inline-flex items-center gap-1">
          <Arrow className="h-3 w-3" aria-hidden="true" />
          {change}
          <span className="sr-only"> ({m.direction.toLowerCase()})</span>
        </span>
      </td>
    </tr>
  );
}

function ChangeItem({ change: n }: { change: NodeChange }) {
  const badge = n.kind === "CHANGED"
    ? <span className="rounded bg-sky-500/15 px-1.5 py-0.5 text-[10px] font-medium uppercase text-sky-300">Changed</span>
    : n.kind === "ADDED"
      ? <span className="inline-flex items-center gap-1 rounded bg-emerald-500/15 px-1.5 py-0.5 text-[10px] font-medium uppercase text-emerald-300"><PlusCircle className="h-3 w-3" aria-hidden="true" />Added</span>
      : <span className="inline-flex items-center gap-1 rounded bg-rose-500/15 px-1.5 py-0.5 text-[10px] font-medium uppercase text-rose-300"><MinusCircle className="h-3 w-3" aria-hidden="true" />Removed</span>;
  return (
    <li className="rounded-lg border border-white/8 bg-navy-950/50 p-2 text-sm" data-testid="node-change">
      <div className="flex flex-wrap items-center gap-2">
        {badge}
        <span className="text-slate-100">{n.label}</span>
      </div>
      {n.notes.length > 0 && (
        <ul className="mt-1 list-disc pl-5 text-xs text-slate-300">
          {n.notes.map((note) => <li key={note}>{note}</li>)}
        </ul>
      )}
    </li>
  );
}

function FindingList({ title, icon, items, empty, testId }: {
  title: string;
  icon: ReactNode;
  items: FindingRef[];
  empty: string;
  testId: string;
}) {
  return (
    <div data-testid={testId}>
      <h3 className="mb-2 flex items-center gap-1.5 text-xs font-medium uppercase tracking-wide text-slate-400">
        {icon} {title} <span className="text-slate-600">({items.length})</span>
      </h3>
      {items.length === 0 ? (
        <p className="text-xs text-slate-500">{empty}</p>
      ) : (
        <ul className="space-y-1.5">
          {items.map((f, i) => (
            <li key={i} className="flex items-start gap-2 text-xs text-slate-300">
              <SeverityBadge severity={f.severity} />
              <span>{f.title}</span>
            </li>
          ))}
        </ul>
      )}
    </div>
  );
}

/** Both graphs; selecting an operation in one selects its counterpart in the other. */
function SideBySideGraphs({ result }: { result: CompareResponse }) {
  const toAfter = useMemo(() => new Map(result.comparison.matches.map((m) => [m.beforeId, m.afterId])), [result]);
  const toBefore = useMemo(() => new Map(result.comparison.matches.map((m) => [m.afterId, m.beforeId])), [result]);
  const [selected, setSelected] = useState<{ before?: string; after?: string }>({});

  return (
    <section className="card p-4" aria-labelledby="graphs-heading">
      <h2 id="graphs-heading" className="mb-1 text-sm font-medium text-slate-200">Plans side by side</h2>
      <p className="mb-3 text-xs text-slate-500">Select an operation to highlight its counterpart in the other plan.</p>
      <div className="grid gap-4 lg:grid-cols-2">
        {(["before", "after"] as const).map((side) => (
          <div key={side}>
            <h3 className="mb-2 text-xs font-medium uppercase tracking-wide text-slate-400">{side === "before" ? "Before" : "After"}</h3>
            <PlanGraphView
              root={result[side].plan}
              nodeStats={result[side].nodeStats}
              findings={result[side].findings}
              selectedId={selected[side]}
              onSelect={(id) => setSelected(side === "before"
                ? { before: id, after: id ? toAfter.get(id) : undefined }
                : { after: id, before: id ? toBefore.get(id) : undefined })}
              className="h-[380px]"
            />
          </div>
        ))}
      </div>
    </section>
  );
}
