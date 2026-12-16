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
        <ListChecks className="h-4 w-4 text-accent-text" aria-hidden="true" />
        <h2 id="findings-heading" className="text-sm font-medium text-fg">
          Key findings <span className="text-fg-4">({findings.length})</span>
        </h2>
      </div>
      {findings.length === 0 ? (
        <p className="flex items-center gap-2 text-sm text-fg-3">
          <CheckCircle2 className="h-4 w-4 text-ok-text" aria-hidden="true" />
          No issues found by the rule-based checks.
        </p>
      ) : (
        <ul className="space-y-3">
          {findings.map((f, i) => (
            <li key={`${f.ruleId}-${i}`} className="rounded-xl border border-line bg-inset p-3" data-testid="finding">
              <details>
                <summary className="flex cursor-pointer list-none items-start gap-2">
                  <SeverityBadge severity={f.severity} />
                  <span className="text-sm font-medium text-fg">{f.title}</span>
                </summary>
                <div className="mt-3 space-y-3 text-sm text-fg-2">
                  <p>{f.explanation}</p>
                  {f.evidence.length > 0 && (
                    <div>
                      <h3 className="mb-1 text-xs font-medium uppercase tracking-wide text-fg-4">Evidence from the plan</h3>
                      <dl className="grid grid-cols-[auto_1fr] gap-x-4 gap-y-1 font-mono text-xs">
                        {f.evidence.map((e, j) => (
                          <div key={j} className="contents">
                            <dt className="text-fg-4">
                              {e.label}
                              {e.nodeId && nodeLabels[e.nodeId] && f.nodeIds.length > 1 && (
                                <span className="text-fg-4"> · {nodeLabels[e.nodeId]}</span>
                              )}
                            </dt>
                            <dd className="break-all text-fg">{formatValue(e.value)}</dd>
                          </div>
                        ))}
                      </dl>
                    </div>
                  )}
                  <div>
                    <h3 className="mb-1 text-xs font-medium uppercase tracking-wide text-fg-4">What to investigate</h3>
                    <p>{f.suggestedInvestigation}</p>
                  </div>
                  <div>
                    <h3 className="mb-1 text-xs font-medium uppercase tracking-wide text-fg-4">Limitations</h3>
                    <p className="text-fg-3">{f.limitations}</p>
                  </div>
                  <p className="text-xs text-fg-4">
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
