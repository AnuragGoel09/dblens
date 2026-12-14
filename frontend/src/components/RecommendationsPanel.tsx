import { useState } from "react";
import { Check, Copy, Lightbulb } from "lucide-react";
import type { IndexRecommendation } from "../api/plans";
import ExplainAction from "./ExplainAction";

export default function RecommendationsPanel({ recommendations, planInput }: {
  recommendations: IndexRecommendation[];
  /** Original plan text; enables the optional "Explain with AI" action per recommendation. */
  planInput?: string;
}) {
  return (
    <section className="card p-4" aria-labelledby="recommendations-heading">
      <div className="mb-3 flex items-center gap-2">
        <Lightbulb className="h-4 w-4 text-accent-purple" aria-hidden="true" />
        <h2 id="recommendations-heading" className="text-sm font-medium text-slate-200">
          Index recommendations <span className="text-slate-500">({recommendations.length})</span>
        </h2>
      </div>
      {recommendations.length === 0 ? (
        <p className="text-sm text-slate-400">
          No index suggestions. DBLens only suggests an index when the plan shows work it would avoid and the
          condition is simple enough to be sure which columns to index.
        </p>
      ) : (
        <ul className="space-y-4">
          {recommendations.map((r, index) => (
            <li key={r.id} className="space-y-2 text-sm text-slate-300" data-testid="recommendation">
              <SqlBlock sql={r.sql} />
              <p>{r.rationale}</p>
              <p className="text-slate-400">
                <span className="font-medium text-slate-300">Trade-offs: </span>
                {r.tradeOffs}
              </p>
              <ul className="list-disc space-y-1 pl-5 text-slate-400">
                {r.caveats.map((c, i) => (
                  <li key={i}>{c}</li>
                ))}
              </ul>
              <p className="text-xs text-slate-500">Confidence: {r.confidence.toLowerCase()}</p>
              {planInput !== undefined && (
                <ExplainAction
                  compact
                  planInput={planInput}
                  scope={{ type: "RECOMMENDATION", recommendationIndex: index }}
                  label="Explain this recommendation with AI"
                />
              )}
            </li>
          ))}
        </ul>
      )}
      <p className="mt-4 border-t border-white/8 pt-3 text-xs text-slate-500">
        DBLens never runs these statements. Review and test them on a non-production copy first.
      </p>
    </section>
  );
}

function SqlBlock({ sql }: { sql: string }) {
  const [copied, setCopied] = useState(false);

  async function copy() {
    try {
      await navigator.clipboard.writeText(sql);
      setCopied(true);
      setTimeout(() => setCopied(false), 1500);
    } catch {
      // Clipboard can be unavailable (insecure context); the SQL stays selectable.
    }
  }

  return (
    <div className="flex items-start gap-2 rounded-xl border border-white/10 bg-navy-950 p-3">
      <pre className="flex-1 overflow-x-auto font-mono text-xs text-emerald-200">
        <code>{sql}</code>
      </pre>
      <button
        type="button"
        onClick={copy}
        className="shrink-0 rounded-lg p-1.5 text-slate-400 hover:bg-white/5 hover:text-slate-200"
        aria-label={copied ? "Copied" : "Copy SQL"}
      >
        {copied ? <Check className="h-4 w-4 text-emerald-400" /> : <Copy className="h-4 w-4" />}
      </button>
    </div>
  );
}
