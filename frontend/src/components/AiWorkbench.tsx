import { useState } from "react";
import { Bot, MessagesSquare, Scale, Sparkles } from "lucide-react";
import type { AnalysisResponse } from "../api/plans";
import { allNodes, describeNode } from "../lib/plan";
import ExplainAction from "./ExplainAction";
import AskPlanPanel from "./AskPlanPanel";
import ReviewPanel from "./ReviewPanel";

type Tab = "explain" | "ask" | "review";

const TABS: { id: Tab; label: string; icon: typeof Bot }[] = [
  { id: "explain", label: "Explain", icon: Sparkles },
  { id: "ask", label: "Ask the plan", icon: MessagesSquare },
  { id: "review", label: "Second opinion", icon: Scale },
];

/**
 * The optional AI tools for one analysis. Core analysis never depends on them; each one is grounded in
 * the deterministic results and checked against the plan.
 */
export default function AiWorkbench({ analysis, planInput }: { analysis: AnalysisResponse; planInput?: string }) {
  const [tab, setTab] = useState<Tab>("explain");
  const nodeLabels = Object.fromEntries(allNodes(analysis.plan).map((n) => [n.id, describeNode(n)]));

  return (
    <section className="card mt-6 space-y-3 p-4" aria-labelledby="ai-heading">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="flex items-center gap-2">
          <Bot className="h-4 w-4 text-accent-purple" aria-hidden="true" />
          <h2 id="ai-heading" className="text-sm font-medium text-slate-200">AI analysis (optional)</h2>
        </div>
        <div role="tablist" aria-label="AI tools" className="flex gap-1 rounded-xl border border-white/8 bg-navy-950/60 p-1">
          {TABS.map(({ id, label, icon: Icon }) => (
            <button key={id} type="button" role="tab" id={`ai-tab-${id}`} aria-selected={tab === id} aria-controls={`ai-panel-${id}`}
              onClick={() => setTab(id)}
              className={`inline-flex items-center gap-1.5 rounded-lg px-3 py-1 text-xs transition ${tab === id
                ? "bg-accent-purple/20 text-white" : "text-slate-400 hover:text-slate-200"}`}>
              <Icon className="h-3.5 w-3.5" aria-hidden="true" /> {label}
            </button>
          ))}
        </div>
      </div>
      {/* Panels stay mounted so a conversation or review survives switching tabs. */}
      <div role="tabpanel" id="ai-panel-explain" aria-labelledby="ai-tab-explain" hidden={tab !== "explain"}>
        <ExplainAction planInput={planInput} scope={{ type: "PLAN" }} label="Explain this plan with AI" nodeLabels={nodeLabels} allowQuestion />
      </div>
      <div role="tabpanel" id="ai-panel-ask" aria-labelledby="ai-tab-ask" hidden={tab !== "ask"}>
        <AskPlanPanel planInput={planInput} nodeLabels={nodeLabels} />
      </div>
      <div role="tabpanel" id="ai-panel-review" aria-labelledby="ai-tab-review" hidden={tab !== "review"}>
        <ReviewPanel planInput={planInput} findings={analysis.findings} recommendations={analysis.recommendations} nodeLabels={nodeLabels} />
      </div>
    </section>
  );
}
