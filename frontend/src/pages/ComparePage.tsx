import { useState } from "react";
import { AlertCircle, ArrowLeftRight, GitCompare, History, Loader2 } from "lucide-react";
import PageHeader from "../components/PageHeader";
import Placeholder from "../components/Placeholder";
import ComparisonView from "../components/compare/ComparisonView";
import { useComparePlans } from "../api/compare";
import { ApiError } from "../api/client";
import { displayName, loadHistory } from "../lib/history";
import addIndexBefore from "../samples/pairs/add-index-before.json?raw";
import addIndexAfter from "../samples/pairs/add-index-after.json?raw";
import moreWorkMemBefore from "../samples/pairs/more-work-mem-before.json?raw";
import moreWorkMemAfter from "../samples/pairs/more-work-mem-after.json?raw";
import lessWorkMemBefore from "../samples/pairs/less-work-mem-before.json?raw";
import lessWorkMemAfter from "../samples/pairs/less-work-mem-after.json?raw";

/** Real plans of the same query captured before and after one change (fixtures/pairs). */
const EXAMPLES = [
  { id: "add-index", label: "Adding an index", before: addIndexBefore, after: addIndexAfter },
  { id: "more-work-mem", label: "More work_mem for a sort", before: moreWorkMemBefore, after: moreWorkMemAfter },
  { id: "less-work-mem", label: "Less work_mem (a regression)", before: lessWorkMemBefore, after: lessWorkMemAfter },
];

const PLACEHOLDER = `Paste EXPLAIN (ANALYZE, BUFFERS, FORMAT JSON) output.

Use the same query and data for both, ideally run a few times each.`;

export default function ComparePage() {
  const [before, setBefore] = useState("");
  const [after, setAfter] = useState("");
  const [compared, setCompared] = useState<{ before: string; after: string }>();
  const mutation = useComparePlans();
  const history = loadHistory().filter((h) => h.planInput);

  const run = () => {
    if (!before.trim() || !after.trim()) return;
    setCompared({ before, after });
    mutation.mutate({ before, after });
  };

  const loadExample = (id: string) => {
    const example = EXAMPLES.find((e) => e.id === id);
    if (!example) return;
    setBefore(example.before);
    setAfter(example.after);
  };

  const problem = mutation.error instanceof ApiError ? mutation.error.problem : undefined;

  return (
    <>
      <PageHeader
        title="Compare Plans"
        description="Compare a plan before and after a change, such as a new index or a setting, to see what improved and what regressed."
      />

      <section className="card p-4" aria-label="Plans to compare">
        <div className="mb-3 flex flex-wrap items-center gap-2 text-xs">
          <span className="text-slate-500">Try an example (real PostgreSQL 16 plans):</span>
          {EXAMPLES.map((e) => (
            <button key={e.id} type="button" onClick={() => loadExample(e.id)}
              className="rounded-full border border-white/10 px-3 py-1 text-slate-300 hover:border-accent-purple/50 hover:text-white">
              {e.label}
            </button>
          ))}
        </div>
        <div className="grid gap-4 lg:grid-cols-2">
          <PlanInput label="Before" value={before} onChange={setBefore} history={history} />
          <PlanInput label="After" value={after} onChange={setAfter} history={history} />
        </div>
        <div className="mt-3 flex flex-wrap items-center gap-2">
          <button type="button" className="btn-primary" onClick={run} disabled={!before.trim() || !after.trim() || mutation.isPending}>
            {mutation.isPending ? <Loader2 className="h-4 w-4 animate-spin" aria-hidden="true" /> : <GitCompare className="h-4 w-4" aria-hidden="true" />}
            Compare
          </button>
          <button type="button" className="btn-secondary" onClick={() => { setBefore(after); setAfter(before); }}
            disabled={!before && !after}>
            <ArrowLeftRight className="h-4 w-4" aria-hidden="true" /> Swap
          </button>
          <span className="text-xs text-slate-500">DBLens never runs your SQL and keeps nothing on the server.</span>
        </div>
      </section>

      {mutation.error && (
        <div role="alert" className="mt-4 flex gap-3 rounded-xl border border-rose-400/30 bg-rose-500/10 p-3 text-sm text-rose-200">
          <AlertCircle className="mt-0.5 h-4 w-4 shrink-0" aria-hidden="true" />
          <div>
            <p className="font-medium">{problem?.title ?? "Comparison failed"}</p>
            <p className="mt-0.5 text-rose-200/80">
              {problem ? mutation.error.message : "Could not reach the DBLens API. Check that the backend is running."}
            </p>
          </div>
        </div>
      )}

      <div className="mt-6">
        {mutation.data && compared ? (
          <ComparisonView result={mutation.data} beforeInput={compared.before} afterInput={compared.after} />
        ) : (
          <Placeholder
            className="min-h-60"
            icon={GitCompare}
            title="Before / after comparison"
            description="Execution and planning time, buffers and disk spills, scan and join strategies, operations added or removed, and findings resolved or introduced, with both plans side by side."
          />
        )}
      </div>
    </>
  );
}

function PlanInput({ label, value, onChange, history }: {
  label: string;
  value: string;
  onChange: (v: string) => void;
  history: ReturnType<typeof loadHistory>;
}) {
  const id = `plan-${label.toLowerCase()}`;
  return (
    <div className="space-y-2">
      <div className="flex items-center justify-between gap-2">
        <label htmlFor={id} className="text-sm font-medium text-slate-200">{label}</label>
        {history.length > 0 && (
          <label className="flex items-center gap-1.5 text-xs text-slate-500">
            <History className="h-3.5 w-3.5" aria-hidden="true" />
            <span className="sr-only">{label}: </span>
            <select className="rounded-md border border-white/10 bg-navy-950 px-2 py-1 text-xs text-slate-300" value=""
              aria-label={`${label} plan from history`}
              onChange={(e) => {
                const entry = history.find((h) => h.id === e.target.value);
                if (entry?.planInput) onChange(entry.planInput);
              }}>
              <option value="">From history…</option>
              {history.map((h) => (
                <option key={h.id} value={h.id}>{displayName(h)} · {new Date(h.createdAt).toLocaleString()}</option>
              ))}
            </select>
          </label>
        )}
      </div>
      <textarea id={id} value={value} onChange={(e) => onChange(e.target.value)} placeholder={PLACEHOLDER} spellCheck={false}
        className="input h-56 resize-y font-mono text-xs" aria-label={`${label} execution plan (JSON)`} />
    </div>
  );
}
