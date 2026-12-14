import { CheckCircle2, ListChecks } from "lucide-react";
import type { Finding } from "../api/plans";
import SeverityBadge from "./SeverityBadge";
import ExplainAction from "./ExplainAction";

function formatValue(value: Finding["evidence"][number]["value"]): string {
  if (typeof value === "number") return value.toLocaleString("en-US", { maximumFractionDigits: 3 });
  return String(value);
}

export default function FindingsPanel({ findings, nodeLabels, planInput }: {
  findings: Finding[];
  /** Short label per node id, e.g. "Seq Scan on orders". */
  nodeLabels: Record<string, string>;
  /** Original plan text; enables the optional "Explain with AI" action per finding. */
  planInput?: string;
}) {
  return (
    <section className="card p-4" aria-labelledby="findings-heading">
      <div className="mb-3 flex items-center gap-2">
        <ListChecks className="h-4 w-4 text-accent-purple" aria-hidden="true" />
        <h2 id="findings-heading" className="text-sm font-medium text-slate-200">
          Key findings <span className="text-slate-500">({findings.length})</span>
        </h2>
      </div>
      {findings.length === 0 ? (
        <p className="flex items-center gap-2 text-sm text-slate-400">
          <CheckCircle2 className="h-4 w-4 text-emerald-400" aria-hidden="true" />
          No issues found by the rule-based checks.
        </p>
      ) : (
        <ul className="space-y-3">
          {findings.map((f, i) => (
            <li key={`${f.ruleId}-${i}`} className="rounded-xl border border-white/8 bg-navy-950/50 p-3" data-testid="finding">
              <details>
                <summary className="flex cursor-pointer list-none items-start gap-2">
                  <SeverityBadge severity={f.severity} />
                  <span className="text-sm font-medium text-slate-100">{f.title}</span>
                </summary>
                <div className="mt-3 space-y-3 text-sm text-slate-300">
                  <p>{f.explanation}</p>
                  {f.evidence.length > 0 && (
                    <div>
                      <h3 className="mb-1 text-xs font-medium uppercase tracking-wide text-slate-500">Evidence from the plan</h3>
                      <dl className="grid grid-cols-[auto_1fr] gap-x-4 gap-y-1 font-mono text-xs">
                        {f.evidence.map((e, j) => (
                          <div key={j} className="contents">
                            <dt className="text-slate-500">
                              {e.label}
                              {e.nodeId && nodeLabels[e.nodeId] && f.nodeIds.length > 1 && (
                                <span className="text-slate-600"> · {nodeLabels[e.nodeId]}</span>
                              )}
                            </dt>
                            <dd className="break-all text-slate-200">{formatValue(e.value)}</dd>
                          </div>
                        ))}
                      </dl>
                    </div>
                  )}
                  <div>
                    <h3 className="mb-1 text-xs font-medium uppercase tracking-wide text-slate-500">What to investigate</h3>
                    <p>{f.suggestedInvestigation}</p>
                  </div>
                  <div>
                    <h3 className="mb-1 text-xs font-medium uppercase tracking-wide text-slate-500">Limitations</h3>
                    <p className="text-slate-400">{f.limitations}</p>
                  </div>
                  <p className="text-xs text-slate-500">
                    Confidence: {f.confidence.toLowerCase()} · rule <code>{f.ruleId}</code>
                  </p>
                  {planInput !== undefined && (
                    <ExplainAction
                      compact
                      planInput={planInput}
                      scope={{ type: "FINDING", findingIndex: i }}
                      label="Explain this finding with AI"
                      nodeLabels={nodeLabels}
                    />
                  )}
                </div>
              </details>
            </li>
          ))}
        </ul>
      )}
    </section>
  );
}
