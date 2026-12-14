import { fireEvent, screen, within } from "@testing-library/react";
import { renderApp } from "../test/renderApp";
import { checkJson } from "../lib/checkJson";
import type { AnalysisResponse } from "../api/plans";
import { loadHistory } from "../lib/history";

const HEALTH = { status: "UP", version: "0.1.0", database: { status: "UP" } };

const ANALYSIS: AnalysisResponse = {
  analysisId: "6f1c1c2e-0000-4000-8000-000000000000",
  summary: {
    nodeCount: 2,
    maxDepth: 1,
    rootNodeType: "Hash Join",
    capabilities: { costs: true, actuals: true, timing: true, buffers: true },
    settings: {},
    unavailableMetrics: [],
  },
  metrics: {
    planningTimeMs: 0.25,
    executionTimeMs: 42.5,
    totalCost: 4834.24,
    estimatedRows: 3900,
    actualRows: 4000,
    sharedHitBlocks: 1876,
    sharedReadBlocks: 0,
  },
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
        details: {},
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

/** Routes fetch calls: health for the sidebar, and the analyze endpoint with the given reply. */
function mockApi(analyze: { status: number; body: unknown } | "network-error") {
  return vi.spyOn(globalThis, "fetch").mockImplementation(async (url) => {
    const json = (status: number, body: unknown) =>
      new Response(JSON.stringify(body), { status, headers: { "Content-Type": "application/json" } });
    if (String(url).endsWith("/health")) return json(200, HEALTH);
    if (analyze === "network-error") throw new TypeError("Failed to fetch");
    return json(analyze.status, analyze.body);
  });
}

function typePlan(text: string) {
  fireEvent.change(screen.getByLabelText(/execution plan \(json\)/i), { target: { value: text } });
}

describe("checkJson", () => {
  it("classifies empty, valid and invalid input", () => {
    expect(checkJson("   ").kind).toBe("empty");
    expect(checkJson('[{"Plan":{}}]').kind).toBe("valid");
    expect(checkJson("{oops").kind).toBe("invalid");
  });
});

describe("AnalyzerPage", () => {
  it("never shows fabricated metrics before an analysis exists", () => {
    mockApi({ status: 200, body: ANALYSIS });
    renderApp("/app/analyze");
    for (const label of ["Execution time", "Total cost", "Rows processed"]) {
      expect(screen.getByLabelText(`${label} value`)).toHaveTextContent("—");
    }
  });

  it("disables Analyze until something is pasted", () => {
    mockApi({ status: 200, body: ANALYSIS });
    renderApp("/app/analyze");
    const button = screen.getByRole("button", { name: /^analyze$/i });
    expect(button).toBeDisabled();
    typePlan('[{"Plan": {"Node Type": "Result"}}]');
    expect(button).toBeEnabled();
  });

  it("loads the bundled sample plan", () => {
    mockApi({ status: 200, body: ANALYSIS });
    renderApp("/app/analyze");
    fireEvent.click(screen.getByRole("button", { name: /load sample plan/i }));
    expect((screen.getByLabelText(/execution plan \(json\)/i) as HTMLTextAreaElement).value).toContain('"Node Type": "Hash Join"');
    expect(screen.getByText("Valid JSON.")).toBeInTheDocument();
  });

  it("sends the pasted text and shows real metrics and the plan tree", async () => {
    const fetchSpy = mockApi({ status: 200, body: ANALYSIS });
    renderApp("/app/analyze");
    typePlan('[{"Plan": {"Node Type": "Hash Join"}}]');
    fireEvent.click(screen.getByRole("button", { name: /^analyze$/i }));

    expect(await screen.findByLabelText("Execution time value")).toHaveTextContent("42.5 ms");
    expect(screen.getByLabelText("Total cost value")).toHaveTextContent("4,834.24");
    expect(screen.getByLabelText("Rows processed value")).toHaveTextContent("4,000");

    const tree = screen.getByRole("list", { name: "Plan nodes" });
    expect(within(tree).getByText("Hash Join")).toBeInTheDocument();
    const scan = within(tree).getByTestId("plan-node-n1");
    expect(scan).toHaveTextContent("orders");
    expect(scan).toHaveTextContent("actual rows 490 (49 loops)");

    expect(scan).toHaveTextContent("self 58%");
    expect(within(scan).getByText("Warning")).toBeInTheDocument();

    const call = fetchSpy.mock.calls.find(([url]) => String(url).endsWith("/plans/analyze"));
    expect(call?.[1]?.method).toBe("POST");
    expect(JSON.parse(String(call?.[1]?.body))).toEqual({ plan: '[{"Plan": {"Node Type": "Hash Join"}}]' });
  });

  it("shows findings with evidence and limitations, and copyable index SQL", async () => {
    mockApi({ status: 200, body: ANALYSIS });
    renderApp("/app/analyze");
    typePlan("[]");
    fireEvent.click(screen.getByRole("button", { name: /^analyze$/i }));

    const finding = await screen.findByTestId("finding");
    expect(finding).toHaveTextContent("Sequential scan on orders reads 200,000 rows to return 4,000");
    expect(finding).toHaveTextContent("Warning");
    expect(finding).toHaveTextContent("Rows removed by filter");
    expect(finding).toHaveTextContent("196,000");
    expect(finding).toHaveTextContent("A sequential scan is often the right plan.");

    const rec = screen.getByTestId("recommendation");
    expect(rec).toHaveTextContent("CREATE INDEX CONCURRENTLY idx_orders_status ON orders (status);");
    expect(within(rec).getByRole("button", { name: /copy sql/i })).toBeInTheDocument();
    expect(within(rec).getByRole("button", { name: /explain this recommendation with ai/i })).toBeInTheDocument();
    expect(screen.getByText(/never runs these statements/i)).toBeInTheDocument();
  });

  it("shows the interactive graph, opens the full view link and saves to local history", async () => {
    mockApi({ status: 200, body: ANALYSIS });
    renderApp("/app/analyze");
    typePlan("[]");
    fireEvent.click(screen.getByRole("button", { name: /^analyze$/i }));

    expect(await screen.findByTestId("plan-graph")).toBeInTheDocument();
    expect(screen.getByTestId("node-detail")).toHaveTextContent("Seq Scan on orders");
    expect(screen.getByRole("link", { name: /open full view/i })).toHaveAttribute("href", `/app/plans/${ANALYSIS.analysisId}`);
    expect(loadHistory().map((e) => e.id)).toEqual([ANALYSIS.analysisId]);
  });

  it("says so when the checks find nothing", async () => {
    mockApi({ status: 200, body: { ...ANALYSIS, findings: [], recommendations: [] } });
    renderApp("/app/analyze");
    typePlan("[]");
    fireEvent.click(screen.getByRole("button", { name: /^analyze$/i }));
    expect(await screen.findByText(/no issues found/i)).toBeInTheDocument();
    expect(screen.getByText(/no index suggestions/i)).toBeInTheDocument();
  });

  it("explains estimate-only plans instead of showing zeros", async () => {
    mockApi({
      status: 200,
      body: {
        ...ANALYSIS,
        summary: {
          ...ANALYSIS.summary,
          capabilities: { costs: true, actuals: false, timing: false, buffers: false },
          unavailableMetrics: ["executionTimeMs", "actualRows"],
        },
        metrics: { totalCost: 4834.24, estimatedRows: 3900 },
        nodeStats: {},
        findings: [],
        recommendations: [],
      },
    });
    renderApp("/app/analyze");
    typePlan("[]");
    fireEvent.click(screen.getByRole("button", { name: /^analyze$/i }));

    expect(await screen.findByText(/estimates only/i)).toBeInTheDocument();
    expect(screen.getByLabelText("Execution time value")).toHaveTextContent("—");
    expect(screen.getByText(/not in this plan: executionTimeMs, actualRows/i)).toBeInTheDocument();
  });

  it("shows the server's explanation for an unreadable plan", async () => {
    mockApi({
      status: 422,
      body: {
        status: 422,
        code: "UNPARSEABLE_PLAN",
        reason: "NOT_A_PLAN",
        title: "Unreadable execution plan",
        detail: "This looks like text-format EXPLAIN output.",
      },
    });
    renderApp("/app/analyze");
    typePlan("Seq Scan on orders (cost=0.00..1.00 rows=1 width=4)");
    fireEvent.click(screen.getByRole("button", { name: /^analyze$/i }));

    const alert = await screen.findByRole("alert");
    expect(alert).toHaveTextContent("Unreadable execution plan");
    expect(alert).toHaveTextContent("text-format EXPLAIN output");
  });

  it("says when the API cannot be reached", async () => {
    mockApi("network-error");
    renderApp("/app/analyze");
    typePlan("[]");
    fireEvent.click(screen.getByRole("button", { name: /^analyze$/i }));
    expect(await screen.findByRole("alert")).toHaveTextContent(/could not reach the dblens api/i);
  });

  it("saves the analysis under the name given, and renaming afterwards updates it", async () => {
    mockApi({ status: 200, body: ANALYSIS });
    renderApp("/app/analyze");
    typePlan("[]");
    const name = screen.getByLabelText("Name for this analysis (optional)");
    fireEvent.change(name, { target: { value: "pending orders, before index" } });
    fireEvent.click(screen.getByRole("button", { name: /^analyze$/i }));
    await screen.findByTestId("finding");
    expect(loadHistory()[0]?.name).toBe("pending orders, before index");

    fireEvent.change(name, { target: { value: "pending orders, baseline" } });
    fireEvent.blur(name);
    expect(loadHistory()[0]?.name).toBe("pending orders, baseline");
  });
});
