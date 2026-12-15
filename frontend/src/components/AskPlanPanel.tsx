import { useRef, useState, type FormEvent } from "react";
import { AlertTriangle, Lightbulb, Loader2, MessageSquare, RotateCcw, Search, Send } from "lucide-react";
import { useMutation, useQueryClient } from "@tanstack/react-query";
import { askPlan, type AgentAnswer, type AskInput, type ChatTurn } from "../api/ai";
import { ApiError } from "../api/client";
import { AiReadinessLine } from "./AiReadiness";
import { useAiReadiness } from "./useAiReadiness";
import AiFooter from "./AiFooter";

const STARTERS = [
  "Why is this query slow?",
  "Which operation should I fix first?",
  "Would an index help here?",
  "Explain this plan as if I'm new to PostgreSQL.",
];

/** Turns sent back with each question; the server keeps no conversation. */
const HISTORY_EXCHANGES = 4;

interface Exchange {
  question: string;
  answer?: AgentAnswer;
  error?: unknown;
}

/**
 * "Ask the plan": a chat where the model looks things up in the plan (operations, findings, index
 * recommendations) before answering. Every answer shows what it looked at and which numbers DBLens could
 * not find in the plan. The conversation lives only in this page.
 */
export default function AskPlanPanel({ planInput, nodeLabels = {} }: {
  planInput?: string;
  nodeLabels?: Record<string, string>;
}) {
  const { blocker, demoNote, settings } = useAiReadiness(planInput);
  const [exchanges, setExchanges] = useState<Exchange[]>([]);
  const [draft, setDraft] = useState("");
  const endRef = useRef<HTMLDivElement>(null);
  const queryClient = useQueryClient();
  const mutation = useMutation({
    mutationFn: (input: AskInput) => askPlan(input),
    onSettled: () => void queryClient.invalidateQueries({ queryKey: ["ai-status"] }),
  });
  const browserOllama = settings.mode === "ollama-browser";
  const disabledReason = blocker ?? (browserOllama
    ? "Ask the plan needs a model the server can call: use the free demo or your own key in Settings."
    : undefined);

  const send = async (question: string) => {
    const q = question.trim();
    if (!q || !planInput || disabledReason || mutation.isPending) return;
    const history: ChatTurn[] = exchanges
      .filter((e) => e.answer)
      .slice(-HISTORY_EXCHANGES)
      .flatMap((e) => [
        { role: "user" as const, content: e.question },
        { role: "assistant" as const, content: e.answer!.answer },
      ]);
    setDraft("");
    setExchanges((list) => [...list, { question: q }]);
    let update: Partial<Exchange>;
    try {
      update = { answer: await mutation.mutateAsync({ planInput, question: q, history }) };
    } catch (error) {
      update = { error };
    }
    setExchanges((list) => list.map((e, i) => (i === list.length - 1 ? { ...e, ...update } : e)));
    endRef.current?.scrollIntoView?.({ behavior: "smooth", block: "nearest" });
  };

  const onSubmit = (e: FormEvent) => {
    e.preventDefault();
    void send(draft);
  };

  return (
    <div className="space-y-3" data-testid="ask-plan">
      <p className="text-xs text-slate-400">
        Ask anything about this plan. The AI can look up operations, findings and index recommendations (never your
        database), and every number in its answer is checked against the plan.
      </p>

      {exchanges.length === 0 && (
        <div className="flex flex-wrap gap-2">
          {STARTERS.map((s) => (
            <button key={s} type="button" onClick={() => void send(s)} disabled={Boolean(disabledReason) || mutation.isPending}
              className="rounded-full border border-white/10 bg-navy-950 px-3 py-1 text-xs text-slate-300 transition hover:border-accent-purple/50 hover:text-white disabled:cursor-not-allowed disabled:opacity-50">
              {s}
            </button>
          ))}
        </div>
      )}

      {exchanges.length > 0 && (
        <ol className="space-y-4" aria-label="Conversation" aria-live="polite">
          {exchanges.map((e, i) => (
            <li key={i} className="space-y-2">
              <p className="ml-auto w-fit max-w-[85%] rounded-2xl rounded-br-sm bg-accent-purple/20 px-3 py-2 text-sm text-slate-100">
                {e.question}
              </p>
              {e.answer && (
                <AnswerBubble answer={e.answer} nodeLabels={nodeLabels} onFollowUp={(q) => void send(q)}
                  disabled={mutation.isPending || Boolean(disabledReason)} />
              )}
              {e.error !== undefined && <ErrorBubble error={e.error} />}
              {!e.answer && e.error === undefined && (
                <p className="inline-flex items-center gap-2 text-xs text-slate-400">
                  <Loader2 className="h-3.5 w-3.5 animate-spin" aria-hidden="true" /> Looking through the plan…
                </p>
              )}
            </li>
          ))}
        </ol>
      )}
      <div ref={endRef} />

      <form onSubmit={onSubmit} className="flex items-center gap-2">
        <input
          type="text"
          value={draft}
          maxLength={1000}
          onChange={(e) => setDraft(e.target.value)}
          placeholder={exchanges.length ? "Ask a follow-up…" : "e.g. Why does the hash join take so long?"}
          aria-label="Question about the plan"
          disabled={Boolean(disabledReason)}
          className="input flex-1"
        />
        <button type="submit" className="btn-primary" disabled={!draft.trim() || Boolean(disabledReason) || mutation.isPending}>
          {mutation.isPending ? <Loader2 className="h-4 w-4 animate-spin" aria-hidden="true" /> : <Send className="h-4 w-4" aria-hidden="true" />}
          Ask
        </button>
        {exchanges.length > 0 && (
          <button type="button" className="btn-secondary" onClick={() => setExchanges([])} disabled={mutation.isPending}
            title="Start a new conversation">
            <RotateCcw className="h-4 w-4" aria-hidden="true" />
            <span className="sr-only">New conversation</span>
          </button>
        )}
      </form>
      <AiReadinessLine blocker={disabledReason} demoNote={demoNote} showSettingsLink={Boolean(disabledReason)} />
    </div>
  );
}

function AnswerBubble({ answer, nodeLabels, onFollowUp, disabled }: {
  answer: AgentAnswer;
  nodeLabels: Record<string, string>;
  onFollowUp: (q: string) => void;
  disabled: boolean;
}) {
  const unverified = answer.verification.unverifiedNumbers;
  return (
    <div className="max-w-[95%] space-y-2 rounded-2xl rounded-bl-sm border border-accent-purple/25 bg-accent-purple/5 p-3 text-sm"
      data-testid="agent-answer">
      {!answer.structured && (
        <p className="flex items-start gap-2 text-xs text-amber-200">
          <AlertTriangle className="mt-0.5 h-3.5 w-3.5 shrink-0" aria-hidden="true" />
          The model didn't return a structured answer, so it couldn't be fully checked.
        </p>
      )}
      <p className={`whitespace-pre-line ${answer.answerVerified ? "text-slate-100" : "text-amber-100"}`} data-verified={answer.answerVerified}>
        {answer.answer}
      </p>
      {unverified.length > 0 && (
        <p role="alert" className="flex items-start gap-2 rounded-lg border border-amber-400/30 bg-amber-400/10 p-2 text-xs text-amber-200">
          <AlertTriangle className="mt-0.5 h-3.5 w-3.5 shrink-0" aria-hidden="true" />
          Not found in your plan: {unverified.join(", ")}. Treat those numbers with caution.
        </p>
      )}
      {answer.nodeIds.length > 0 && (
        <p className="flex flex-wrap gap-1.5 text-[11px]">
          {answer.nodeIds.map((id) => (
            <span key={id} className="rounded bg-white/5 px-1.5 py-0.5 font-mono text-slate-300">{nodeLabels[id] ?? id}</span>
          ))}
        </p>
      )}
      {answer.hypotheses.length > 0 && (
        <div>
          <h4 className="mb-1 flex items-center gap-1.5 text-xs font-medium uppercase tracking-wide text-slate-400">
            <Lightbulb className="h-3.5 w-3.5 text-sky-300" aria-hidden="true" /> Possible causes (not verifiable from the plan)
          </h4>
          <ul className="list-disc space-y-1 pl-5 text-slate-300">
            {answer.hypotheses.map((h, i) => <li key={i}>{h.text}</li>)}
          </ul>
        </div>
      )}
      {answer.lookups.length > 0 && (
        <details className="text-[11px] text-slate-500">
          <summary className="inline-flex cursor-pointer items-center gap-1">
            <Search className="h-3 w-3" aria-hidden="true" /> Looked at {answer.lookups.length} thing{answer.lookups.length === 1 ? "" : "s"} in the plan
          </summary>
          <ul className="mt-1 list-disc pl-5">
            {answer.lookups.map((l, i) => <li key={i}>{l}</li>)}
          </ul>
        </details>
      )}
      {answer.followUps.length > 0 && (
        <div className="flex flex-wrap gap-1.5">
          {answer.followUps.map((q) => (
            <button key={q} type="button" onClick={() => onFollowUp(q)} disabled={disabled}
              className="inline-flex items-center gap-1 rounded-full border border-white/10 px-2.5 py-0.5 text-[11px] text-slate-300 hover:border-accent-purple/50 hover:text-white disabled:opacity-50">
              <MessageSquare className="h-3 w-3" aria-hidden="true" /> {q}
            </button>
          ))}
        </div>
      )}
      <AiFooter provider={answer.provider} model={answer.model} anonymized={answer.anonymized} />
    </div>
  );
}

function ErrorBubble({ error }: { error: unknown }) {
  const problem = error instanceof ApiError ? error.problem : undefined;
  return (
    <p role="alert" className="rounded-lg border border-rose-400/30 bg-rose-500/10 p-2 text-xs text-rose-200">
      <span className="font-medium">{problem?.title ?? "AI request failed"}: </span>
      {problem && error instanceof Error ? error.message : "Could not reach the DBLens API."}
    </p>
  );
}
