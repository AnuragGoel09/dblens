import type { AnalysisResponse } from "../api/plans";

/** A small, realistic analysis (shape of the hash-join fixture) for page tests. */
export const SAMPLE_ANALYSIS: AnalysisResponse = {
  analysisId: "6f1c1c2e-0000-4000-8000-000000000000",
  summary: {
    nodeCount: 2,
    maxDepth: 1,
    rootNodeType: "Hash Join",
    capabilities: { costs: true, actuals: true, timing: true, buffers: true },
    settings: {},
    unavailableMetrics: [],
  },
  metrics: { planningTimeMs: 0.25, executionTimeMs: 42.5, totalCost: 4834.24, estimatedRows: 3900, actualRows: 4000, sharedHitBlocks: 1876, sharedReadBlocks: 0 },
  plan: {
    id: "n0",
    depth: 0,
    nodeType: "Hash Join",
    estimates: { totalCost: 4834.24, planRows: 3900 },
    actuals: { totalTimeMs: 42.5, rows: 4000, loops: 1 },
    details: {},
    children: [
      {
        id: "n1",
        depth: 1,
        nodeType: "Seq Scan",
        relationName: "orders",
        estimates: { planRows: 3900 },
        actuals: { totalTimeMs: 0.5, rows: 10, loops: 49 },
        details: { Filter: "(status = 'pending'::text)" },
        children: [],
      },
    ],
  },
  nodeStats: {
    n0: { nodeId: "n0", inclusiveTimeMs: 42.5, selfTimeMs: 18, selfTimeShare: 0.42, timingPrecise: true },
    n1: { nodeId: "n1", inclusiveTimeMs: 24.5, selfTimeMs: 24.5, selfTimeShare: 0.58, timingPrecise: true },
  },
  findings: [
    {
      ruleId: "seq-scan-filter-discards-rows",
      severity: "WARNING",
      confidence: "MEDIUM",
      title: "Sequential scan on orders reads 200,000 rows to return 4,000",
      explanation: "The sequential scan reads 200,000 rows of orders and the filter discards 196,000 of them (98%).",
      nodeIds: ["n1"],
      evidence: [{ nodeId: "n1", label: "Rows removed by filter", value: 196000 }],
      suggestedInvestigation: "If this query runs often, an index on the filtered column(s) would help.",
      limitations: "A sequential scan is often the right plan.",
    },
  ],
  recommendations: [
    {
      id: "rec-1",
      relation: "orders",
      columns: ["status"],
      sql: "CREATE INDEX CONCURRENTLY idx_orders_status ON orders (status);",
      rationale: "An index on (status) lets PostgreSQL read only the matching rows.",
      tradeOffs: "Every index slows down INSERT, UPDATE and DELETE.",
      caveats: ["Check existing indexes first."],
      confidence: "MEDIUM",
      basedOn: ["seq-scan-filter-discards-rows"],
      nodeIds: ["n1"],
    },
  ],
};
