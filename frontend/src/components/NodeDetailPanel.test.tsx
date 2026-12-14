import { render, screen } from "@testing-library/react";
import NodeDetailPanel from "./NodeDetailPanel";
import type { Finding, PlanNode } from "../api/plans";

const scan: PlanNode = {
  id: "n2",
  depth: 1,
  nodeType: "Index Scan",
  relationName: "orders",
  indexName: "idx_orders_customer_id",
  parentRelationship: "Inner",
  estimates: { startupCost: 0.29, totalCost: 4.4, planRows: 10, planWidth: 16 },
  actuals: { startupTimeMs: 0.003, totalTimeMs: 0.005, rows: 10, loops: 4999 },
  buffers: { sharedHit: 20000, sharedRead: 3, tempRead: 0, tempWritten: 0 },
  details: { "Index Cond": "(customer_id = c.id)", "Scan Direction": "Forward" },
  children: [],
};

const finding: Finding = {
  ruleId: "nested-loop-repeated-inner", severity: "INFO", confidence: "MEDIUM",
  title: "Nested loop runs its inner side 4,999 times", explanation: "e", nodeIds: ["n0", "n2"],
  evidence: [], suggestedInvestigation: "s", limitations: "l",
};

describe("NodeDetailPanel", () => {
  it("prompts for a selection when nothing is selected", () => {
    render(<NodeDetailPanel />);
    expect(screen.getByText(/select an operation/i)).toBeInTheDocument();
  });

  it("shows estimates, actuals across loops, buffers, details and related findings", () => {
    render(
      <NodeDetailPanel
        node={scan}
        stats={{ nodeId: "n2", inclusiveTimeMs: 24.995, selfTimeMs: 24.995, selfTimeShare: 0.78, timingPrecise: true }}
        findings={[finding]}
      />,
    );
    const panel = screen.getByTestId("node-detail");
    expect(panel).toHaveTextContent("Index Scan using idx_orders_customer_id on orders");
    expect(panel).toHaveTextContent("Inner");
    expect(panel).toHaveTextContent("Nested loop runs its inner side 4,999 times");
    expect(panel).toHaveTextContent("Loops4,999");
    expect(panel).toHaveTextContent("Actual (all loops)49,990");
    expect(panel).toHaveTextContent("Shared hit20,000");
    expect(panel).toHaveTextContent("(78%)");
    expect(panel).toHaveTextContent("(customer_id = c.id)");
  });

  it("says 'not available' instead of zero for missing values", () => {
    render(<NodeDetailPanel node={{ ...scan, actuals: undefined, buffers: undefined }} />);
    expect(screen.getAllByText("not available").length).toBeGreaterThan(3);
    expect(screen.getByText(/add buffers/i)).toBeInTheDocument();
  });

  it("warns when derived times are approximate", () => {
    render(<NodeDetailPanel node={scan} stats={{ nodeId: "n2", inclusiveTimeMs: 2, selfTimeMs: 2, timingPrecise: false }} />);
    expect(screen.getByText(/approximate/i)).toBeInTheDocument();
  });
});
