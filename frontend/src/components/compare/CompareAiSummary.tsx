import { useState } from "react";
import { Bot, Loader2 } from "lucide-react";
import { useMutation, useQueryClient } from "@tanstack/react-query";
import { explainComparison, type ExplainComparisonInput } from "../../api/ai";
import { ApiError } from "../../api/client";
import { AiReadinessLine } from "../AiReadiness";
import { useAiReadiness } from "../useAiReadiness";
import ExplanationPanel from "../ExplanationPanel";

/**
 * "Explain the change with AI": a summary of why the after plan is faster or slower, grounded in the
 * deterministic comparison and checked against both plans. Ids in the answer are "b…" (before) or "a…" (after).
 */
export default function CompareAiSummary({ before, after, beforeLabels, afterLabels }: {
  before: string;
  after: string;
  beforeLabels: Record<string, string>;
  afterLabels: Record<string, string>;
}) {
  const { blocker, demoNote } = useAiReadiness(before && after ? before : undefined);
  const [question, setQuestion] = useState("");
  const queryClient = useQueryClient();
  const mutation = useMutation({
    mutationFn: (input: ExplainComparisonInput) => explainComparison(input),
    onSettled: () => void queryClient.invalidateQueries({ queryKey: ["ai-status"] }),
  });
  const nodeLabels: Record<string, string> = {};
  for (const [id, label] of Object.entries(beforeLabels)) nodeLabels[`b${id.slice(1)}`] = `before: ${label}`;
  for (const [id, label] of Object.entries(afterLabels)) nodeLabels[`a${id.slice(1)}`] = `after: ${label}`;
  const problem = mutation.error instanceof ApiError ? mutation.error.problem : undefined;

  return (
    <section className="card space-y-3 p-4" aria-labelledby="compare-ai-heading">
      <div className="flex items-center gap-2">
        <Bot className="h-4 w-4 text-accent-purple" aria-hidden="true" />
        <h2 id="compare-ai-heading" className="text-sm font-medium text-slate-200">AI summary of the change (optional)</h2>
      </div>
      <p className="text-xs text-slate-400">
        Why the after plan is faster or slower, in plain language. Built on the comparison above, with every number checked
        against both plans.
      </p>
      <input type="text" value={question} maxLength={1000} onChange={(e) => setQuestion(e.target.value)} className="input"
        aria-label="Question about the change" placeholder="Optional: ask something specific, e.g. is the speed-up real or caching?" />
      <div className="flex flex-wrap items-center gap-2">
        <button type="button" className="btn-secondary" disabled={Boolean(blocker) || mutation.isPending} title={blocker}
          onClick={() => mutation.mutate({ before, after, question })}>
          {mutation.isPending ? <Loader2 className="h-3.5 w-3.5 animate-spin" aria-hidden="true" /> : <Bot className="h-3.5 w-3.5" aria-hidden="true" />}
          {mutation.isPending ? "Explaining…" : "Explain the change with AI"}
        </button>
        <AiReadinessLine blocker={blocker} demoNote={demoNote} />
      </div>
      {mutation.error && (
        <p role="alert" className="rounded-lg border border-rose-400/30 bg-rose-500/10 p-2 text-xs text-rose-200">
          <span className="font-medium">{problem?.title ?? "AI request failed"}: </span>
          {problem ? mutation.error.message : "Could not reach the DBLens API."}
        </p>
      )}
      {mutation.data && <ExplanationPanel explanation={mutation.data} nodeLabels={nodeLabels} />}
    </section>
  );
}
