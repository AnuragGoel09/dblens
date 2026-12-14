import type { AnalysisResponse, PlanNode } from "../api/plans";
import { autoName, cleanName, MAX_NAME_LENGTH } from "./planName";

const node = (id: string, nodeType: string, relationName?: string, children: PlanNode[] = []): PlanNode => ({
  id, depth: 0, nodeType, relationName, estimates: {}, details: {}, children,
});

function analysis(plan: PlanNode, metrics: AnalysisResponse["metrics"]): AnalysisResponse {
  return {
    analysisId: "x",
    summary: { nodeCount: 1, maxDepth: 0, rootNodeType: plan.nodeType, capabilities: { costs: true, actuals: true, timing: true, buffers: true }, settings: {}, unavailableMetrics: [] },
    metrics, plan, nodeStats: {}, findings: [], recommendations: [],
  };
}

describe("autoName", () => {
  it("names a single scan by its table and time", () => {
    expect(autoName(analysis(node("n0", "Seq Scan", "orders"), { executionTimeMs: 12.5 }))).toBe("Seq Scan on orders · 12.5 ms");
  });

  it("lists the tables under a join, in plan order and once each", () => {
    const plan = node("n0", "Hash Join", undefined, [node("n1", "Seq Scan", "orders"), node("n2", "Hash", undefined, [node("n3", "Seq Scan", "customers")]), node("n4", "Seq Scan", "orders")]);
    expect(autoName(analysis(plan, { executionTimeMs: 13.02 }))).toBe("Hash Join · orders, customers · 13.0 ms");
  });

  it("shortens long table lists", () => {
    const plan = node("n0", "Append", undefined, ["a", "b", "c", "d", "e"].map((t, i) => node(`n${i + 1}`, "Seq Scan", t)));
    expect(autoName(analysis(plan, { executionTimeMs: 2000 }))).toBe("Append · a, b, c +2 more · 2.00 s");
  });

  it("uses the planner cost when there are no timings, and nothing when there is neither", () => {
    expect(autoName(analysis(node("n0", "Sort", undefined, [node("n1", "Seq Scan", "orders")]), { totalCost: 4834.9 })))
      .toBe("Sort · orders · cost 4,834.9");
    expect(autoName(analysis(node("n0", "Result"), {}))).toBe("Result");
  });
});

describe("cleanName", () => {
  it("trims, collapses spaces, caps the length and treats blank as no name", () => {
    expect(cleanName("  orders   before  ")).toBe("orders before");
    expect(cleanName("   ")).toBeUndefined();
    expect(cleanName(undefined)).toBeUndefined();
    expect(cleanName("x".repeat(500))).toHaveLength(MAX_NAME_LENGTH);
  });
});
