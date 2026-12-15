import { useMemo, useState } from "react";
import { Link } from "react-router";
import {
  AlertCircle,
  Bot,
  Clock,
  Coins,
  FileJson,
  Lightbulb,
  ListChecks,
  Maximize2,
  ListTree,
  Network,
  Rows3,
  Sparkles,
} from "lucide-react";
import PageHeader from "../components/PageHeader";
import MetricCard from "../components/MetricCard";
import Placeholder from "../components/Placeholder";
import PlanTree from "../components/PlanTree";
import FindingsPanel from "../components/FindingsPanel";
import RecommendationsPanel from "../components/RecommendationsPanel";
import { allNodes, describeNode, severityByNode } from "../lib/plan";
import { renameAnalysis, saveAnalysis } from "../lib/history";
import { autoName, MAX_NAME_LENGTH } from "../lib/planName";
import PlanExplorer from "../components/PlanExplorer";
import AiWorkbench from "../components/AiWorkbench";
import ExportBar from "../components/ExportBar";
import { analysisReport } from "../api/report";
import { fileBase } from "../lib/download";
import { checkJson } from "../lib/checkJson";
import { formatMs, formatNumber } from "../lib/format";
import { useAnalyzePlan, type AnalysisResponse } from "../api/plans";
import { ApiError } from "../api/client";
import samplePlan from "../samples/hash-join.json?raw";

const PLACEHOLDER = `Paste the output of:

EXPLAIN (ANALYZE, BUFFERS, FORMAT JSON) <your query>;

JSON copied from psql's normal output (with + at line ends) works too.
DBLens never runs your SQL. Only the plan is analyzed.`;

export default function AnalyzerPage() {
  const [input, setInput] = useState("");
  const state = useMemo(() => checkJson(input), [input]);
  const analysis = useAnalyzePlan();
  // The text that produced the current result (the editor may have changed since).
  const [analyzedInput, setAnalyzedInput] = useState<string>();
  // Optional name for Plan History and Compare, e.g. "orders by status, before index".
  const [name, setName] = useState("");

  const result = analysis.data;
  const error = analysis.error;

  return (
    <>
      <PageHeader
        title="Query Analyzer"
        description="Paste a PostgreSQL execution plan in JSON format to see its structure, costs and timings."
      />

      <section className="card p-4" aria-labelledby="plan-input-label">
        <div className="mb-2 flex items-center justify-between gap-2">
          <label id="plan-input-label" htmlFor="plan-input" className="text-sm font-medium text-slate-300">
            Execution plan (JSON)
          </label>
          <button
            type="button"
            className="inline-flex items-center gap-1.5 text-xs text-violet-300 hover:text-violet-200"
            onClick={() => setInput(samplePlan)}
          >
            <FileJson className="h-3.5 w-3.5" aria-hidden="true" /> Load sample plan
          </button>
        </div>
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
            {state.kind === "invalid" && (
              <span className="text-slate-400">
                Not plain JSON yet. That's fine for psql output; the server will check it.
              </span>
            )}
          </p>
          <div className="flex flex-col gap-2 sm:flex-row sm:items-center">
            <input
              type="text"
              value={name}
              maxLength={MAX_NAME_LENGTH}
              onChange={(e) => setName(e.target.value)}
              // Renaming after analyzing updates the saved entry too.
              onBlur={() => result && renameAnalysis(result.analysisId, name)}
              placeholder="Name (optional), e.g. orders by status, before index"
              aria-label="Name for this analysis (optional)"
              className="input sm:w-80"
            />
            <button
              type="button"
              className="btn-primary"
              disabled={state.kind === "empty" || analysis.isPending}
              onClick={() =>
                analysis.mutate(input, {
                  onSuccess: (data) => {
                    setAnalyzedInput(input);
                    saveAnalysis(data, new Date(), input, name);
                  },
                })
              }
            >
              <Sparkles className="h-4 w-4" aria-hidden="true" />
              {analysis.isPending ? "Analyzing…" : "Analyze"}
            </button>
          </div>
        </div>
      </section>

      {error && <AnalysisError error={error} />}

      <div className="mt-6 grid gap-4 sm:grid-cols-3">
        <MetricCard
          label="Execution time"
          icon={Clock}
          value={formatMs(result?.metrics.executionTimeMs)}
          hint={result?.metrics.planningTimeMs !== undefined ? `Planning ${formatMs(result.metrics.planningTimeMs)}` : undefined}
        />
        <MetricCard
          label="Total cost"
          icon={Coins}
          value={formatNumber(result?.metrics.totalCost)}
          hint="Planner units; compare within one environment"
        />
        <MetricCard
          label="Rows processed"
          icon={Rows3}
          value={formatNumber(result?.metrics.actualRows)}
          hint={result?.metrics.estimatedRows !== undefined ? `Estimated ${formatNumber(result.metrics.estimatedRows)}` : undefined}
        />
      </div>

      {result ? (
        <PlanStructure result={result} />
      ) : (
        <Placeholder
          className="mt-6"
          icon={ListTree}
          title="Plan structure"
          description="Analyze a plan to see every operation with its estimated and actual rows, time and cost."
        />
      )}

      {result && (
        <ExportBar
          className="mt-4"
          getMarkdown={(anonymize) => analysisReport(analyzedInput ?? input, { title: name.trim() || autoName(result), anonymize })}
          jsonData={{ kind: "analysis", name: name.trim() || autoName(result), analysis: result }}
          fileBase={fileBase(name.trim() || autoName(result), "analysis")}
        />
      )}

      {result ? (
        <section className="mt-6" aria-labelledby="graph-heading">
          <div className="mb-3 flex items-center justify-between gap-2">
            <h2 id="graph-heading" className="text-sm font-medium text-slate-200">
              Execution plan graph
            </h2>
            <Link
              to={`/app/plans/${result.analysisId}`}
              className="inline-flex items-center gap-1.5 text-xs text-violet-300 hover:text-violet-200"
            >
              <Maximize2 className="h-3.5 w-3.5" aria-hidden="true" /> Open full view
            </Link>
          </div>
          <PlanExplorer key={result.analysisId} analysis={result} planInput={analyzedInput} />
          <p className="mt-2 text-xs text-slate-500">
            Colour shows the share of execution time spent in each operation itself (or of planner cost for
            estimate-only plans). Arrows show rows flowing up to the operation that uses them; thicker means more rows.
          </p>
        </section>
      ) : (
        <Placeholder
          className="mt-6 min-h-60"
          icon={Network}
          title="Execution plan graph"
          description="Analyze a plan to see every operation as an interactive graph, with expensive operations highlighted. Zoom, pan and select an operation to inspect it."
        />
      )}

      <div className="mt-6 grid items-start gap-4 lg:grid-cols-2">
        {result ? (
          <>
            <FindingsPanel
              findings={result.findings}
              nodeLabels={Object.fromEntries(allNodes(result.plan).map((n) => [n.id, describeNode(n)]))}
              planInput={analyzedInput}
            />
            <RecommendationsPanel recommendations={result.recommendations} planInput={analyzedInput} />
          </>
        ) : (
          <>
            <Placeholder
              icon={ListChecks}
              title="Key findings"
              description="Evidence-backed issues such as row misestimates, wasteful filters, repeated work and disk spills, each with severity, evidence and limitations."
            />
            <Placeholder
              icon={Lightbulb}
              title="Index recommendations"
              description="Conservative, copyable CREATE INDEX suggestions with write and storage trade-offs. Never executed automatically."
            />
          </>
        )}
      </div>

      {result ? (
        <AiWorkbench key={result.analysisId} analysis={result} planInput={analyzedInput} />
      ) : (
        <section className="card mt-6 space-y-3 p-4" aria-labelledby="ai-heading">
          <div className="flex items-center gap-2">
            <Bot className="h-4 w-4 text-accent-purple" aria-hidden="true" />
            <h2 id="ai-heading" className="text-sm font-medium text-slate-200">AI analysis (optional)</h2>
          </div>
          <p className="text-sm text-slate-500">
            Analyze a plan, then get a plain-language explanation, ask questions the AI answers by looking things up in the
            plan, or get a second opinion on the findings. Every number is checked against your plan. Uses the free demo,
            your own API key, or Ollama on your computer (see Settings).
          </p>
        </section>
      )}
    </>
  );
}

function PlanStructure({ result }: { result: AnalysisResponse }) {
  const { summary, metrics } = result;
  const missing = summary.unavailableMetrics;
  return (
    <section className="card mt-6 p-4" aria-labelledby="plan-structure-heading">
      <div className="mb-3 flex flex-wrap items-baseline justify-between gap-2">
        <h2 id="plan-structure-heading" className="text-sm font-medium text-slate-200">
          Plan structure
        </h2>
        <p className="text-xs text-slate-500">
          {summary.nodeCount} nodes · depth {summary.maxDepth}
          {metrics.sharedHitBlocks !== undefined &&
            ` · buffers ${formatNumber(metrics.sharedHitBlocks)} hit / ${formatNumber(metrics.sharedReadBlocks) ?? "n/a"} read`}
        </p>
      </div>
      {!summary.capabilities.actuals && (
        <p className="mb-3 rounded-lg border border-amber-400/20 bg-amber-400/5 p-2 text-xs text-amber-200">
          This plan has estimates only. Re-run with EXPLAIN (ANALYZE, BUFFERS, FORMAT JSON) to see actual rows,
          timings and buffer usage.
        </p>
      )}
      <PlanTree root={result.plan} nodeStats={result.nodeStats} nodeSeverity={severityByNode(result.findings)} />
      {missing.length > 0 && (
        <p className="mt-3 text-xs text-slate-500">Not in this plan: {missing.join(", ")}.</p>
      )}
    </section>
  );
}

function AnalysisError({ error }: { error: Error }) {
  const problem = error instanceof ApiError ? error.problem : undefined;
  return (
    <div role="alert" className="mt-4 flex gap-3 rounded-xl border border-rose-400/30 bg-rose-500/10 p-3 text-sm text-rose-200">
      <AlertCircle className="mt-0.5 h-4 w-4 shrink-0" aria-hidden="true" />
      <div>
        <p className="font-medium">{problem?.title ?? "Analysis failed"}</p>
        <p className="mt-0.5 text-rose-200/80">
          {problem ? error.message : "Could not reach the DBLens API. Check that the backend is running."}
        </p>
      </div>
    </div>
  );
}
