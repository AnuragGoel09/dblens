import { useMutation } from "@tanstack/react-query";
import { apiFetch } from "./client";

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
  findings: unknown[];
  recommendations: unknown[];
}

/** Sends the pasted text as-is; the server accepts JSON and psql's aligned output. */
export function analyzePlan(planText: string): Promise<AnalysisResponse> {
  return apiFetch<AnalysisResponse>("/plans/analyze", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ plan: planText }),
  });
}

export function useAnalyzePlan() {
  return useMutation({ mutationFn: analyzePlan });
}
