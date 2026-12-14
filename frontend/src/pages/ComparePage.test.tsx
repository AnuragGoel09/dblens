import { fireEvent, screen, within } from "@testing-library/react";
import { renderApp } from "../test/renderApp";
import { SAMPLE_ANALYSIS } from "../test/sampleAnalysis";
import type { CompareResponse } from "../api/compare";

const HEALTH = { status: "UP", version: "test", database: { status: "UP" } };

const RESULT: CompareResponse = {
  before: SAMPLE_ANALYSIS,
  after: SAMPLE_ANALYSIS,
  comparison: {
    verdict: "FASTER",
    verdictBasis: "execution time",
    headline: "59.1% faster (15.655 ms → 6.402 ms)",
    metrics: [
      { key: "executionTimeMs", label: "Execution time", unit: "ms", before: 15.655, after: 6.402, change: -9.253, changePercent: -59.1, direction: "IMPROVED" },
      { key: "tempWrittenBlocks", label: "Temp blocks written (disk spill)", unit: "blocks", before: 0, after: 0, change: 0, direction: "UNCHANGED" },
      { key: "sharedReadBlocks", label: "Shared blocks read", unit: "blocks", direction: "UNAVAILABLE" },
    ],
    nodeChanges: [
      { kind: "CHANGED", beforeId: "n1", afterId: "n1", label: "Bitmap Heap Scan on orders", notes: ["Seq Scan → Bitmap Heap Scan"] },
      { kind: "ADDED", afterId: "n2", label: "Bitmap Index Scan using idx_orders_status", notes: [] },
    ],
    matches: [{ beforeId: "n0", afterId: "n0" }],
    findings: {
      resolved: [{ ruleId: "seq-scan-filter-discards-rows", severity: "WARNING", title: "Sequential scan on orders reads 200,000 rows to return 4,000", nodeId: "n1" }],
      introduced: [],
      persisting: [],
    },
    warnings: ["Each plan is a single run."],
  },
};

const json = (body: unknown, status = 200) =>
  new Response(JSON.stringify(body), { status, headers: { "Content-Type": "application/json" } });

function mockApi(reply: { status: number; body: unknown }) {
  return vi.spyOn(globalThis, "fetch").mockImplementation(async (url) => {
    if (String(url).endsWith("/health")) return json(HEALTH);
    if (String(url).endsWith("/ai/status")) return json({ demoAvailable: false, demoRemainingToday: 0, demoDailyLimit: 5, customEndpointsAllowed: false, presets: [] });
    return json(reply.body, reply.status);
  });
}

describe("ComparePage", () => {
  it("shows no results before comparing", () => {
    mockApi({ status: 200, body: RESULT });
    renderApp("/app/compare");
    expect(screen.getByRole("button", { name: /^compare$/i })).toBeDisabled();
    expect(screen.queryByTestId("comparison")).not.toBeInTheDocument();
  });

  it("loads a real example pair and shows the verdict, metrics, plan changes and findings", async () => {
    const spy = mockApi({ status: 200, body: RESULT });
    renderApp("/app/compare");
    fireEvent.click(screen.getByRole("button", { name: "Adding an index" }));
    expect((screen.getByLabelText("Before execution plan (JSON)") as HTMLTextAreaElement).value).toContain("Seq Scan");
    expect((screen.getByLabelText("After execution plan (JSON)") as HTMLTextAreaElement).value).toContain("Bitmap Heap Scan");
    fireEvent.click(screen.getByRole("button", { name: /^compare$/i }));

    expect(await screen.findByTestId("headline")).toHaveTextContent("59.1% faster");
    const call = spy.mock.calls.find((c) => String(c[0]).endsWith("/plans/compare"));
    const body = JSON.parse(String((call?.[1] as RequestInit).body));
    expect(Object.keys(body)).toEqual(["before", "after"]);

    const time = screen.getByText("Execution time").closest("tr");
    expect(time).toHaveAttribute("data-direction", "IMPROVED");
    expect(time).toHaveTextContent("-59.1%");
    expect(screen.getByText("Shared blocks read").closest("tr")).toHaveTextContent("n/a");

    const changes = screen.getAllByTestId("node-change");
    expect(changes[0]).toHaveTextContent("Seq Scan → Bitmap Heap Scan");
    expect(changes[1]).toHaveTextContent("Added");
    expect(within(screen.getByTestId("resolved")).getByText(/Sequential scan on orders/)).toBeInTheDocument();
    expect(screen.getByText("Each plan is a single run.")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: /explain the change with ai/i })).toBeInTheDocument();
  });

  it("swaps the two plans", () => {
    mockApi({ status: 200, body: RESULT });
    renderApp("/app/compare");
    fireEvent.change(screen.getByLabelText("Before execution plan (JSON)"), { target: { value: "first" } });
    fireEvent.change(screen.getByLabelText("After execution plan (JSON)"), { target: { value: "second" } });
    fireEvent.click(screen.getByRole("button", { name: /swap/i }));
    expect(screen.getByLabelText("Before execution plan (JSON)")).toHaveValue("second");
    expect(screen.getByLabelText("After execution plan (JSON)")).toHaveValue("first");
  });

  it("shows which plan could not be read", async () => {
    mockApi({
      status: 422,
      body: { type: "about:blank", status: 422, code: "UNPARSEABLE_PLAN", title: "Unreadable execution plan", detail: "The \"after\" plan: This looks like text-format EXPLAIN output." },
    });
    renderApp("/app/compare");
    fireEvent.change(screen.getByLabelText("Before execution plan (JSON)"), { target: { value: "[]" } });
    fireEvent.change(screen.getByLabelText("After execution plan (JSON)"), { target: { value: "Seq Scan" } });
    fireEvent.click(screen.getByRole("button", { name: /^compare$/i }));
    expect(await screen.findByRole("alert")).toHaveTextContent("The \"after\" plan");
  });
});
