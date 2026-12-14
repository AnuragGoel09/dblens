import type { Finding, NodeStats, PlanNode } from "../api/plans";
import { buildPlanGraph, edgeWidth, heatFor, selfCostShare } from "./planGraph";

function node(id: string, depth: number, extra: Partial<PlanNode> = {}, children: PlanNode[] = []): PlanNode {
  return { id, depth, nodeType: "Seq Scan", estimates: {}, details: {}, children, ...extra };
}

// Hash Join (n0) ← Seq Scan orders (n1), Hash (n2) ← Seq Scan customers (n3)
const plan = node("n0", 0, { nodeType: "Hash Join", estimates: { totalCost: 100, planRows: 10 }, actuals: { rows: 4000, loops: 1, totalTimeMs: 13 } }, [
  node("n1", 1, { relationName: "orders", estimates: { totalCost: 60, planRows: 3900 }, actuals: { rows: 4000, loops: 1, totalTimeMs: 9 } }),
  node("n2", 1, { nodeType: "Hash", estimates: { totalCost: 30, planRows: 20000 }, actuals: { rows: 20000, loops: 1, totalTimeMs: 3 } }, [
    node("n3", 2, { relationName: "customers", estimates: { totalCost: 30, planRows: 20000 }, actuals: { rows: 20000, loops: 1, totalTimeMs: 1.3 } }),
  ]),
]);

const stats = (share: number, precise = true): NodeStats => ({ nodeId: "x", selfTimeShare: share, inclusiveTimeMs: 1, timingPrecise: precise });

const finding = (severity: Finding["severity"], nodeIds: string[]): Finding => ({
  ruleId: "r", severity, confidence: "HIGH", title: "t", explanation: "e", nodeIds, evidence: [],
  suggestedInvestigation: "s", limitations: "l",
});

describe("buildPlanGraph", () => {
  it("creates one node per operation and one edge per parent-child pair", () => {
    const g = buildPlanGraph(plan);
    expect(g.nodes.map((n) => n.id)).toEqual(["n0", "n1", "n2", "n3"]);
    expect(g.edges.map((e) => `${e.source}->${e.target}`)).toEqual(["n0->n1", "n0->n2", "n2->n3"]);
    expect(g.nodes[1]?.data.label).toBe("Seq Scan on orders");
  });

  it("colours by reliable self-time share", () => {
    const g = buildPlanGraph(plan, {
      nodeStats: { n0: stats(0.05), n1: stats(0.66), n2: stats(0.2), n3: stats(0.9, false) },
    });
    const heat = Object.fromEntries(g.nodes.map((n) => [n.id, n.data.heat]));
    expect(heat).toEqual({ n0: "low", n1: "high", n2: "medium", n3: "none" });
    expect(g.nodes[1]?.data.shareKind).toBe("time");
  });

  it("falls back to self cost share for estimate-only plans", () => {
    const g = buildPlanGraph(plan);
    const n1 = g.nodes.find((n) => n.id === "n1");
    expect(n1?.data.shareKind).toBe("cost");
    expect(n1?.data.share).toBeCloseTo(0.6);
    expect(g.nodes.find((n) => n.id === "n0")?.data.share).toBeCloseTo(0.1);
  });

  it("marks nodes with their most severe finding", () => {
    const g = buildPlanGraph(plan, { findings: [finding("INFO", ["n1"]), finding("WARNING", ["n1"]), finding("INFO", ["n3"])] });
    expect(g.nodes.find((n) => n.id === "n1")?.data.severity).toBe("WARNING");
    expect(g.nodes.find((n) => n.id === "n1")?.data.findingCount).toBe(2);
    expect(g.nodes.find((n) => n.id === "n0")?.data.severity).toBeUndefined();
  });

  it("hides descendants of collapsed nodes and counts them", () => {
    const g = buildPlanGraph(plan, { collapsed: new Set(["n2"]) });
    expect(g.nodes.map((n) => n.id)).toEqual(["n0", "n1", "n2"]);
    expect(g.edges).toHaveLength(2);
    const n2 = g.nodes.find((n) => n.id === "n2");
    expect(n2?.data.collapsed).toBe(true);
    expect(n2?.data.hiddenCount).toBe(1);
  });

  it("labels edges with actual rows across loops, or estimates marked as such", () => {
    const loops = node("n0", 0, {}, [node("n1", 1, { estimates: { planRows: 10 }, actuals: { rows: 10, loops: 49 } })]);
    expect(buildPlanGraph(loops).edges[0]).toMatchObject({ rows: 490, rowsEstimated: false });
    const est = node("n0", 0, {}, [node("n1", 1, { estimates: { planRows: 3900 } })]);
    expect(buildPlanGraph(est).edges[0]).toMatchObject({ rows: 3900, rowsEstimated: true });
  });
});

describe("helpers", () => {
  it("maps shares to heat", () => {
    expect([heatFor(undefined), heatFor(0.01), heatFor(0.15), heatFor(0.4)]).toEqual(["none", "low", "medium", "high"]);
  });

  it("thickens edges logarithmically and caps them", () => {
    expect(edgeWidth(undefined)).toBe(1);
    expect(edgeWidth(1)).toBe(1);
    expect(edgeWidth(1000)).toBeGreaterThan(edgeWidth(10));
    expect(edgeWidth(1e12)).toBe(6);
  });

  it("does not subtract InitPlans from a node's own cost", () => {
    const withInit = node("n0", 0, { estimates: { totalCost: 100 } }, [
      node("n1", 1, { parentRelationship: "InitPlan", estimates: { totalCost: 40 } }),
      node("n2", 1, { estimates: { totalCost: 50 } }),
    ]);
    expect(selfCostShare(withInit, 100)).toBeCloseTo(0.5);
  });
});
