import { allNodes, describeNode, severityByNode } from "./plan";
import type { Finding, PlanNode } from "../api/plans";

const leaf = (id: string, extra: Partial<PlanNode> = {}): PlanNode => ({
  id, depth: 1, nodeType: "Seq Scan", estimates: {}, details: {}, children: [], ...extra,
});

const finding = (severity: Finding["severity"], nodeIds: string[]): Finding => ({
  ruleId: "r", severity, confidence: "HIGH", title: "t", explanation: "e", nodeIds, evidence: [],
  suggestedInvestigation: "s", limitations: "l",
});

describe("plan helpers", () => {
  it("describes nodes like PostgreSQL's text format", () => {
    expect(describeNode(leaf("n1", { relationName: "orders" }))).toBe("Seq Scan on orders");
    expect(describeNode(leaf("n1", { nodeType: "Index Scan", indexName: "orders_pkey", relationName: "orders" })))
      .toBe("Index Scan using orders_pkey on orders");
  });

  it("walks nodes depth first", () => {
    const root: PlanNode = { ...leaf("n0"), depth: 0, children: [leaf("n1", { children: [leaf("n2")] }), leaf("n3")] };
    expect(allNodes(root).map((n) => n.id)).toEqual(["n0", "n1", "n2", "n3"]);
  });

  it("keeps the most severe finding per node", () => {
    expect(severityByNode([finding("INFO", ["n1"]), finding("WARNING", ["n1", "n2"]), finding("INFO", ["n3"])]))
      .toEqual({ n1: "WARNING", n2: "WARNING", n3: "INFO" });
  });
});
