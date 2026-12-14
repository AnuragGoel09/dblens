import { render, screen, within } from "@testing-library/react";
import { ReviewResult } from "./ReviewPanel";
import type { Review } from "../api/ai";
import type { Finding, IndexRecommendation } from "../api/plans";

const finding = (title: string, severity: Finding["severity"]): Finding => ({
  ruleId: "r", severity, confidence: "HIGH", title, explanation: "", nodeIds: ["n1"], evidence: [],
  suggestedInvestigation: "", limitations: "",
});

const FINDINGS = [finding("Seq scan on orders discards rows", "WARNING"), finding("Hotspot", "INFO"), finding("Spill", "CRITICAL")];
const RECS: IndexRecommendation[] = [{
  id: "rec-1", relation: "orders", columns: ["status"], sql: "CREATE INDEX CONCURRENTLY idx_orders_status ON orders (status);",
  rationale: "", tradeOffs: "", caveats: [], confidence: "MEDIUM", basedOn: [], nodeIds: ["n1"],
}];

const REVIEW: Review = {
  summary: "The filter matters most.",
  findings: [
    { index: 1, verdict: "unsure", priority: 2, reason: "Fast already.", verified: true, unverifiedNumbers: [] },
    { index: 0, verdict: "agree", priority: 1, reason: "Removes 196,000 rows.", verified: true, unverifiedNumbers: [] },
  ],
  indexes: [{
    index: 0, verdict: "change", reason: "Add the join key.", verified: true, unverifiedNumbers: [],
    suggestion: {
      table: "orders", tableKnown: true, checked: true, sql: "CREATE INDEX CONCURRENTLY ON orders (status, customer_id);",
      columns: [{ name: "status", status: "ON_TABLE" }, { name: "customer_id", status: "ON_TABLE" }], include: [],
    },
  }],
  missed: [{ text: "The hash may spill with more rows.", nodeIds: ["n2"], verified: true, unverifiedNumbers: [] }],
  structured: true,
  anonymized: true,
  verification: { allNumbersVerified: true, unverifiedNumbers: [], unknownNodeIds: [] },
  provider: "Groq (DBLens demo)",
};

describe("ReviewResult", () => {
  it("orders findings by the AI's priority and says which had no opinion", () => {
    render(<ReviewResult review={REVIEW} findings={FINDINGS} recommendations={RECS} nodeLabels={{ n2: "Hash" }} />);
    const opinions = screen.getAllByTestId("finding-opinion");
    expect(opinions[0]).toHaveTextContent("#1");
    expect(opinions[0]).toHaveTextContent("agree");
    expect(opinions[0]).toHaveTextContent("Seq scan on orders discards rows");
    expect(opinions[1]).toHaveTextContent("unsure");
    expect(screen.getByText(/No opinion given on “Spill”/)).toBeInTheDocument();
    expect(screen.getByText(/The hash may spill/)).toHaveTextContent("(Hash)");
  });

  it("shows SQL for a proposed index only when the plan confirms every column", () => {
    const { rerender } = render(<ReviewResult review={REVIEW} findings={FINDINGS} recommendations={RECS} nodeLabels={{}} />);
    const index = screen.getByTestId("index-opinion");
    expect(within(index).getByText("CREATE INDEX CONCURRENTLY ON orders (status, customer_id);")).toBeInTheDocument();
    expect(index).toHaveTextContent("Every column is shown on this table");

    const unchecked: Review = {
      ...REVIEW,
      indexes: [{
        ...REVIEW.indexes[0]!,
        suggestion: {
          table: "orders", tableKnown: true, checked: false,
          columns: [{ name: "status", status: "ON_TABLE" }], include: [{ name: "total", status: "NOT_IN_PLAN" }],
        },
      }],
    };
    rerender(<ReviewResult review={unchecked} findings={FINDINGS} recommendations={RECS} nodeLabels={{}} />);
    const flagged = screen.getByTestId("index-opinion");
    expect(flagged).toHaveTextContent("couldn't confirm");
    expect(flagged).toHaveTextContent("total: not in the plan");
    expect(within(flagged).queryByText(/customer_id/)).not.toBeInTheDocument();
  });

  it("warns about numbers that aren't in the plan", () => {
    render(<ReviewResult review={{ ...REVIEW, verification: { allNumbersVerified: false, unverifiedNumbers: ["42%"], unknownNodeIds: [] } }}
      findings={FINDINGS} recommendations={RECS} nodeLabels={{}} />);
    expect(screen.getByRole("alert")).toHaveTextContent("42%");
  });
});
