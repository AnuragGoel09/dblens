import { useMemo, useState } from "react";
import { Bot, Clock, Coins, Lightbulb, ListChecks, Network, Rows3, Sparkles } from "lucide-react";
import PageHeader from "../components/PageHeader";
import MetricCard from "../components/MetricCard";
import Placeholder from "../components/Placeholder";
import { checkJson } from "../lib/checkJson";

const PLACEHOLDER = `Paste the output of:

EXPLAIN (ANALYZE, BUFFERS, FORMAT JSON) <your query>;

DBLens never runs your SQL. Only the plan JSON is analyzed.`;

export default function AnalyzerPage() {
  const [input, setInput] = useState("");
  const state = useMemo(() => checkJson(input), [input]);

  return (
    <>
      <PageHeader
        title="Query Analyzer"
        description="Paste a PostgreSQL execution plan in JSON format to see its structure, costs and bottlenecks."
      />

      <section className="card p-4" aria-labelledby="plan-input-label">
        <label id="plan-input-label" htmlFor="plan-input" className="mb-2 block text-sm font-medium text-slate-300">
          Execution plan (JSON)
        </label>
        <textarea
          id="plan-input"
          value={input}
          onChange={(e) => setInput(e.target.value)}
          placeholder={PLACEHOLDER}
          spellCheck={false}
          className="h-56 w-full resize-y rounded-xl border border-white/10 bg-navy-950 p-3 font-mono text-xs text-slate-200 placeholder:text-slate-600 focus:border-accent-purple/60 focus:outline-none"
        />
        <div className="mt-3 flex flex-col gap-3 sm:flex-row sm:items-center sm:justify-between">
          <p className="text-xs" aria-live="polite">
            {state.kind === "empty" && <span className="text-slate-500">Waiting for input.</span>}
            {state.kind === "valid" && <span className="text-emerald-400">Valid JSON.</span>}
            {state.kind === "invalid" && <span className="text-rose-400">Not valid JSON: {state.message}</span>}
          </p>
          <div className="flex items-center gap-3">
            <span className="text-xs text-slate-500">Plan analysis ships in the next milestone.</span>
            <button type="button" className="btn-primary" disabled title="Available once the plan parser lands (PR 2)">
              <Sparkles className="h-4 w-4" aria-hidden="true" /> Analyze
            </button>
          </div>
        </div>
      </section>

      <div className="mt-6 grid gap-4 sm:grid-cols-3">
        <MetricCard label="Execution time" icon={Clock} />
        <MetricCard label="Total cost" icon={Coins} />
        <MetricCard label="Rows processed" icon={Rows3} />
      </div>

      <Placeholder
        className="mt-6 min-h-72"
        icon={Network}
        title="Execution plan graph"
        description="An interactive graph of every plan node, with expensive operations highlighted. Zoom, pan and select a node to inspect it."
        milestone="PR 4 · Visualization"
      />

      <div className="mt-6 grid gap-4 lg:grid-cols-2">
        <Placeholder
          icon={ListChecks}
          title="Key findings"
          description="Evidence-backed issues such as row misestimates, costly nested loops and disk sorts, each with severity and limitations."
          milestone="PR 3 · Analyzer"
        />
        <Placeholder
          icon={Lightbulb}
          title="Index recommendations"
          description="Conservative, copyable CREATE INDEX suggestions with write and storage trade-offs. Never executed automatically."
          milestone="PR 3 · Analyzer"
        />
      </div>

      <Placeholder
        className="mt-6"
        icon={Bot}
        title="AI analysis (optional)"
        description="Plain-language explanations grounded in the analyzer's findings, using your own API key or a local Ollama model."
        milestone="PR 5 · AI explanation"
      />
    </>
  );
}
