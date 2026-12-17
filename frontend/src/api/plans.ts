import { useMutation } from "@tanstack/react-query";
import { apiFetch } from "./client";
import { EVENTS, counted } from "../lib/analytics";

/** Mirrors the backend plan model. Any optional field is absent when the input did not contain it. */
export interface Estimates {
  startupCost?: number;
  totalCost?: number;
  planRows?: number;
  planWidth?: number;
}

export interface Actuals {
  startupTimeMs?: number;
  totalTimeMs?: number;
  /** Rows per loop. */
  rows?: number;
  loops?: number;
}

export interface Buffers {
  sharedHit?: number;
  sharedRead?: number;
  sharedDirtied?: number;
  sharedWritten?: number;
  localHit?: number;
  localRead?: number;
  localDirtied?: number;
  localWritten?: number;
  tempRead?: number;
  tempWritten?: number;
}

export interface PlanNode {
  id: string;
  depth: number;
  nodeType: string;
  relationName?: string;
  schema?: string;
  alias?: string;
  indexName?: string;
  joinType?: string;
  strategy?: string;
  parentRelationship?: string;
  subplanName?: string;
  parallelAware?: boolean;
  estimates: Estimates;
  actuals?: Actuals;
  buffers?: Buffers;
  details: Record<string, unknown>;
  children: PlanNode[];
}

export interface Capabilities {
  costs: boolean;
  actuals: boolean;
  timing: boolean;
  buffers: boolean;
}

export type Severity = "INFO" | "WARNING" | "CRITICAL";
export type Confidence = "LOW" | "MEDIUM" | "HIGH";

export interface Evidence {
  nodeId?: string;
  label: string;
  value: string | number | boolean;
}

/** One evidence-backed observation from the deterministic analyzer (no AI). */
export interface Finding {
  ruleId: string;
  severity: Severity;
  confidence: Confidence;
  title: string;
  explanation: string;
  nodeIds: string[];
  evidence: Evidence[];
  suggestedInvestigation: string;
  limitations: string;
}

/** Index suggestion. The SQL is text to review; DBLens never executes it. */
export interface IndexRecommendation {
  id: string;
  relation: string;
  columns: string[];
  sql: string;
  rationale: string;
  tradeOffs: string;
  caveats: string[];
  confidence: Confidence;
  basedOn: string[];
  nodeIds: string[];
}

/** Derived per-node values. Absent fields mean the plan lacks the data. */
export interface NodeStats {
  nodeId: string;
  inclusiveTimeMs?: number;
  selfTimeMs?: number;
  /** 0–1 share of execution time spent in the node itself. */
  selfTimeShare?: number;
  selfSharedRead?: number;
  selfTempWritten?: number;
  /** False when PostgreSQL's rounding makes the derived times unreliable. */
  timingPrecise: boolean;
}

export interface AnalysisResponse {
  analysisId: string;
  summary: {
    nodeCount: number;
    maxDepth: number;
    rootNodeType: string;
    capabilities: Capabilities;
    settings: Record<string, string>;
    unavailableMetrics: string[];
  };
  metrics: {
    planningTimeMs?: number;
    executionTimeMs?: number;
    totalCost?: number;
    estimatedRows?: number;
    actualRows?: number;
    sharedHitBlocks?: number;
    sharedReadBlocks?: number;
    tempReadBlocks?: number;
    tempWrittenBlocks?: number;
  };
  plan: PlanNode;
  nodeStats: Record<string, NodeStats>;
  findings: Finding[];
  recommendations: IndexRecommendation[];
}

/** Sends the pasted text as-is; the server accepts JSON and psql's aligned output. */
export function analyzePlan(planText: string): Promise<AnalysisResponse> {
  return apiFetch<AnalysisResponse>("/plans/analyze", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ plan: planText }),
  }).then(counted<AnalysisResponse>(EVENTS.planAnalyzed));
}

export function useAnalyzePlan() {
  return useMutation({ mutationFn: analyzePlan });
}
