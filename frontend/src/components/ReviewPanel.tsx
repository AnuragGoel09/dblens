import { AlertTriangle, CheckCircle2, CircleHelp, Loader2, Scale, XCircle } from "lucide-react";
import { useMutation, useQueryClient } from "@tanstack/react-query";
import { reviewPlan, type CheckedColumn, type Review } from "../api/ai";
import { ApiError } from "../api/client";
import type { Finding, IndexRecommendation } from "../api/plans";
import { AiReadinessLine } from "./AiReadiness";
import { useAiReadiness } from "./useAiReadiness";
import AiFooter from "./AiFooter";
import SeverityBadge from "./SeverityBadge";

const VERDICT_STYLE: Record<string, string> = {
  agree: "bg-emerald-500/15 text-emerald-300",
  keep: "bg-emerald-500/15 text-emerald-300",
  disagree: "bg-rose-500/15 text-rose-300",
  skip: "bg-rose-500/15 text-rose-300",
  unsure: "bg-slate-500/20 text-slate-300",
  change: "bg-sky-500/15 text-sky-300",
};

const COLUMN_STATUS: Record<CheckedColumn["status"], string> = {
  ON_TABLE: "shown on this table in the plan",
  OTHER_TABLE: "shown in the plan, but on another table",
  NOT_IN_PLAN: "not in the plan",
};

/**
 * An AI second opinion on DBLens's own findings and index recommendations. The rule-based results stay
 * the source of truth: this shows where a model agrees, disagrees or would change something, and DBLens
 * checks every number, operation and proposed column against the plan.
 */
export default function ReviewPanel({ planInput, findings, recommendations, nodeLabels = {} }: {
  planInput?: string;
  findings: Finding[];
  recommendations: IndexRecommendation[];
  nodeLabels?: Record<string, string>;
}) {
  const { blocker, demoNote } = useAiReadiness(planInput);
  const queryClient = useQueryClient();
  const mutation = useMutation({
    mutationFn: (input: string) => reviewPlan(input),
    onSettled: () => void queryClient.invalidateQueries({ queryKey: ["ai-status"] }),
  });
  const error = mutation.error;
  const problem = error instanceof ApiError ? error.problem : undefined;

  return (
    <div className="space-y-3" data-testid="review">
      <p className="text-xs text-slate-400">
        A model reviews the {findings.length} rule-based finding{findings.length === 1 ? "" : "s"} and{" "}
        {recommendations.length} index recommendation{recommendations.length === 1 ? "" : "s"}: what it agrees with, what to
        look at first, and anything the rules may have missed. Any index it proposes is checked against the columns your
        plan actually shows.
      </p>
      <div className="flex flex-wrap items-center gap-2">
        <button type="button" className="btn-secondary" onClick={() => planInput && mutation.mutate(planInput)}
          disabled={Boolean(blocker) || mutation.isPending} title={blocker}>
          {mutation.isPending ? <Loader2 className="h-3.5 w-3.5 animate-spin" aria-hidden="true" /> : <Scale className="h-3.5 w-3.5" aria-hidden="true" />}
          {mutation.isPending ? "Reviewing…" : mutation.data ? "Ask again" : "Get a second opinion"}
        </button>
        <AiReadinessLine blocker={blocker} demoNote={demoNote} />
      </div>
      {error && (
        <p role="alert" className="rounded-lg border border-rose-400/30 bg-rose-500/10 p-2 text-xs text-rose-200">
          <span className="font-medium">{problem?.title ?? "AI request failed"}: </span>
          {problem ? error.message : "Could not reach the DBLens API."}
        </p>
      )}
      {mutation.data && (
        <ReviewResult review={mutation.data} findings={findings} recommendations={recommendations} nodeLabels={nodeLabels} />
      )}
    </div>
  );
}

export function ReviewResult({ review, findings, recommendations, nodeLabels }: {
  review: Review;
  findings: Finding[];
  recommendations: IndexRecommendation[];
  nodeLabels: Record<string, string>;
}) {
  const opinions = [...review.findings].sort((a, b) => (a.priority ?? 99) - (b.priority ?? 99));
  const unreviewed = findings.map((_, i) => i).filter((i) => !review.findings.some((f) => f.index === i));
  return (
    <div className="space-y-4 rounded-xl border border-accent-purple/25 bg-accent-purple/5 p-3 text-sm" data-testid="review-result">
      {!review.structured && (
        <p className="flex items-start gap-2 text-xs text-amber-200">
          <AlertTriangle className="mt-0.5 h-3.5 w-3.5 shrink-0" aria-hidden="true" />
          The model didn't return a structured review, so nothing below could be checked against the plan.
        </p>
      )}
      {review.structured && !review.verification.allNumbersVerified && (
        <p role="alert" className="flex items-start gap-2 rounded-lg border border-amber-400/30 bg-amber-400/10 p-2 text-xs text-amber-200">
          <AlertTriangle className="mt-0.5 h-3.5 w-3.5 shrink-0" aria-hidden="true" />
          Some numbers in this review aren't in your plan ({review.verification.unverifiedNumbers.join(", ")}).
        </p>
      )}
      {review.summary && <p className="text-slate-100">{review.summary}</p>}

      {findings.length > 0 && review.structured && (
        <section>
          <h4 className="mb-2 text-xs font-medium uppercase tracking-wide text-slate-400">Findings, in the order to look at them</h4>
          <ol className="space-y-2">
            {opinions.map((o) => (
              <li key={o.index} className="rounded-lg border border-white/8 bg-navy-950/50 p-2" data-testid="finding-opinion">
                <div className="flex flex-wrap items-center gap-2">
                  {o.priority !== undefined && <span className="text-xs font-semibold text-slate-400">#{o.priority}</span>}
                  <Verdict verdict={o.verdict} />
                  {findings[o.index] && <SeverityBadge severity={findings[o.index]!.severity} />}
                  <span className="text-slate-200">{findings[o.index]?.title}</span>
                </div>
                <p className={`mt-1 text-xs ${o.verified ? "text-slate-300" : "text-amber-100"}`}>
                  {o.reason}
                  {!o.verified && <span className="ml-1 text-amber-300">(not in plan: {o.unverifiedNumbers.join(", ")})</span>}
                </p>
              </li>
            ))}
            {unreviewed.map((i) => (
              <li key={`u${i}`} className="rounded-lg border border-white/5 p-2 text-xs text-slate-500">
                No opinion given on “{findings[i]?.title}”.
              </li>
            ))}
          </ol>
        </section>
      )}

      {review.indexes.length > 0 && (
        <section>
          <h4 className="mb-2 text-xs font-medium uppercase tracking-wide text-slate-400">Index recommendations</h4>
          <ul className="space-y-2">
            {review.indexes.map((o) => (
              <li key={o.index} className="space-y-1.5 rounded-lg border border-white/8 bg-navy-950/50 p-2" data-testid="index-opinion">
                <div className="flex flex-wrap items-center gap-2">
                  <Verdict verdict={o.verdict} />
                  <code className="break-all text-xs text-slate-300">{recommendations[o.index]?.sql}</code>
                </div>
                <p className={`text-xs ${o.verified ? "text-slate-300" : "text-amber-100"}`}>{o.reason}</p>
                {o.suggestion && (
                  <div className="rounded-md border border-sky-400/20 bg-sky-400/5 p-2 text-xs">
                    {o.suggestion.checked && o.suggestion.sql ? (
                      <>
                        <p className="mb-1 flex items-center gap-1 text-emerald-300">
                          <CheckCircle2 className="h-3.5 w-3.5" aria-hidden="true" /> Suggested instead. Every column is shown on
                          this table in your plan:
                        </p>
                        <code className="block break-all font-mono text-slate-200">{o.suggestion.sql}</code>
                        <p className="mt-1 text-slate-500">Test it on a copy first. DBLens never runs it.</p>
                      </>
                    ) : (
                      <>
                        <p className="mb-1 flex items-center gap-1 text-amber-200">
                          <AlertTriangle className="h-3.5 w-3.5" aria-hidden="true" /> The AI proposed a different index that DBLens
                          couldn't confirm against your plan, so no SQL is given:
                        </p>
                        <ul className="space-y-0.5">
                          {!o.suggestion.tableKnown && <li>table <code>{o.suggestion.table}</code>: not in the plan</li>}
                          {[...o.suggestion.columns, ...o.suggestion.include].map((c) => (
                            <li key={c.name} className="flex items-center gap-1">
                              {c.status === "ON_TABLE"
                                ? <CheckCircle2 className="h-3 w-3 text-emerald-400" aria-hidden="true" />
                                : <XCircle className="h-3 w-3 text-amber-400" aria-hidden="true" />}
                              <code>{c.name}</code>: {COLUMN_STATUS[c.status]}
                            </li>
                          ))}
                        </ul>
                      </>
                    )}
                  </div>
                )}
              </li>
            ))}
          </ul>
        </section>
      )}

      {review.missed.length > 0 && (
        <section>
          <h4 className="mb-1 flex items-center gap-1.5 text-xs font-medium uppercase tracking-wide text-slate-400">
            <CircleHelp className="h-3.5 w-3.5 text-sky-300" aria-hidden="true" /> Possibly missed by the rules (guesses, check them)
          </h4>
          <ul className="list-disc space-y-1 pl-5 text-slate-300">
            {review.missed.map((m, i) => (
              <li key={i}>
                {m.text}
                {m.nodeIds.length > 0 && (
                  <span className="ml-1 text-[11px] text-slate-500">({m.nodeIds.map((id) => nodeLabels[id] ?? id).join(", ")})</span>
                )}
              </li>
            ))}
          </ul>
        </section>
      )}

      <AiFooter provider={review.provider} model={review.model} anonymized={review.anonymized} />
    </div>
  );
}

function Verdict({ verdict }: { verdict: string }) {
  return (
    <span className={`rounded px-1.5 py-0.5 text-[11px] font-medium uppercase tracking-wide ${VERDICT_STYLE[verdict] ?? VERDICT_STYLE.unsure}`}>
      {verdict}
    </span>
  );
}
