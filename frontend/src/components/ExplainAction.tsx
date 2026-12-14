import { useState } from "react";
import { Link } from "react-router";
import { Bot, Loader2 } from "lucide-react";
import { useMutation, useQueryClient } from "@tanstack/react-query";
import { explain, useAiStatus, type ExplainInput, type ExplainScope } from "../api/ai";
import { ApiError } from "../api/client";
import { getApiKey, loadAiSettings, missingSetup } from "../lib/aiSettings";
import ExplanationPanel from "./ExplanationPanel";

/**
 * An "Explain with AI" button and its result, for a plan, an operation or a finding. Optional: core
 * analysis never depends on it. Needs the original plan text, which the server re-analyzes.
 */
export default function ExplainAction({ planInput, scope, label, nodeLabels, allowQuestion = false, compact = false }: {
  planInput?: string;
  scope: ExplainScope;
  label: string;
  nodeLabels?: Record<string, string>;
  allowQuestion?: boolean;
  compact?: boolean;
}) {
  const status = useAiStatus();
  const [question, setQuestion] = useState("");
  const queryClient = useQueryClient();
  const mutation = useMutation({
    // Wrapped: TanStack Query passes its own context as a second argument, which must not reach explain().
    mutationFn: (input: ExplainInput) => explain(input),
    // The demo allowance changes with every use (and on failures that consume it).
    onSettled: () => void queryClient.invalidateQueries({ queryKey: ["ai-status"] }),
  });

  const settings = loadAiSettings();
  const blocker = !planInput
    ? "The original plan text isn't available for this analysis. Analyze it again to use AI."
    : missingSetup(settings, getApiKey(), status.data?.demoAvailable ?? false);

  const run = () => {
    if (!planInput || blocker) return;
    mutation.mutate({ planInput, scope, question: allowQuestion ? question : undefined });
  };

  const error = mutation.error;
  const problem = error instanceof ApiError ? error.problem : undefined;

  return (
    <div className="space-y-2">
      {allowQuestion && (
        <input
          type="text"
          value={question}
          maxLength={1000}
          onChange={(e) => setQuestion(e.target.value)}
          placeholder="Optional: ask something specific, e.g. why didn't it use an index?"
          aria-label="Question for the AI"
          className="w-full rounded-lg border border-white/10 bg-navy-950 px-3 py-1.5 text-xs text-slate-200 placeholder:text-slate-600 focus:border-accent-purple/60 focus:outline-none"
        />
      )}
      <div className="flex flex-wrap items-center gap-2">
        <button
          type="button"
          onClick={run}
          disabled={Boolean(blocker) || mutation.isPending}
          className={compact
            ? "inline-flex items-center gap-1.5 text-xs text-violet-300 hover:text-violet-200 disabled:cursor-not-allowed disabled:opacity-50"
            : "btn-secondary"}
          title={blocker}
        >
          {mutation.isPending ? <Loader2 className="h-3.5 w-3.5 animate-spin" aria-hidden="true" /> : <Bot className="h-3.5 w-3.5" aria-hidden="true" />}
          {mutation.isPending ? "Explaining…" : label}
        </button>
        {blocker && planInput && (
          <span className="text-xs text-slate-500">
            {blocker} <Link to="/app/settings" className="text-violet-300 hover:underline">Settings</Link>
          </span>
        )}
        {!blocker && settings.mode === "demo" && status.data?.demoAvailable && (
          <span className="text-[11px] text-slate-500">
            Free demo: {status.data.demoRemainingToday} of {status.data.demoDailyLimit} left today
          </span>
        )}
      </div>
      {error && (
        <p role="alert" className="rounded-lg border border-rose-400/30 bg-rose-500/10 p-2 text-xs text-rose-200">
          <span className="font-medium">{problem?.title ?? "AI request failed"}: </span>
          {problem ? error.message : "Could not reach the DBLens API."}
        </p>
      )}
      {mutation.data && <ExplanationPanel explanation={mutation.data} nodeLabels={nodeLabels} />}
    </div>
  );
}
