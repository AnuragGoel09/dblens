import { useMutation } from "@tanstack/react-query";
import { apiFetch } from "./client";
import type { AnalysisResponse } from "./plans";
import { EVENTS, counted } from "../lib/analytics";

export type Verdict = "FASTER" | "SLOWER" | "SIMILAR" | "UNKNOWN";
export type Direction = "IMPROVED" | "REGRESSED" | "UNCHANGED" | "UNAVAILABLE" | "CHANGED";

export interface MetricChange {
  key: string;
  label: string;
  unit: string;
  /** Absent when the plan doesn't have this metric: never shown as zero. */
  before?: number;
  after?: number;
  change?: number;
  changePercent?: number;
  direction: Direction;
}

export interface NodeChange {
  kind: "CHANGED" | "ADDED" | "REMOVED";
  beforeId?: string;
  afterId?: string;
  label: string;
  relation?: string;
  notes: string[];
  beforeSelfMs?: number;
  afterSelfMs?: number;
}

export interface FindingRef {
  ruleId: string;
  severity: "INFO" | "WARNING" | "CRITICAL";
  title: string;
  nodeId?: string;
}

export interface PlanComparison {
  verdict: Verdict;
  verdictBasis: string;
  headline: string;
  metrics: MetricChange[];
  nodeChanges: NodeChange[];
  matches: { beforeId: string; afterId: string }[];
  findings: { resolved: FindingRef[]; introduced: FindingRef[]; persisting: FindingRef[] };
  warnings: string[];
}

export interface CompareResponse {
  before: AnalysisResponse;
  after: AnalysisResponse;
  comparison: PlanComparison;
}

export interface CompareInput {
  before: string;
  after: string;
}

/** Analyzes both plans and compares them. Stateless: nothing is stored, and no SQL is run. */
export function comparePlans(input: CompareInput): Promise<CompareResponse> {
  return apiFetch<CompareResponse>("/plans/compare", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ before: input.before, after: input.after }),
  }).then(counted<CompareResponse>(EVENTS.plansCompared));
}

export function useComparePlans() {
  return useMutation({ mutationFn: (input: CompareInput) => comparePlans(input) });
}
