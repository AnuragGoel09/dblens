import type { AnalysisResponse, Finding } from "../api/plans";
import { clearHistory, deleteAnalysis, displayName, getAnalysis, loadHistory, MAX_ENTRIES, renameAnalysis, saveAnalysis } from "./history";

function analysis(id: string, extra: Partial<AnalysisResponse> = {}): AnalysisResponse {
  return {
    analysisId: id,
    summary: { nodeCount: 1, maxDepth: 0, rootNodeType: "Seq Scan", capabilities: { costs: true, actuals: true, timing: true, buffers: true }, settings: {}, unavailableMetrics: [] },
    metrics: { executionTimeMs: 12.5, totalCost: 100 },
    plan: { id: "n0", depth: 0, nodeType: "Seq Scan", relationName: "orders", estimates: {}, details: {}, children: [] },
    nodeStats: {},
    findings: [],
    recommendations: [],
    ...extra,
  };
}

describe("history", () => {
  it("saves, lists newest first and loads by id", () => {
    expect(saveAnalysis(analysis("a"), new Date("2026-01-01T10:00:00Z"))).toBe(true);
    expect(saveAnalysis(analysis("b"), new Date("2026-01-01T11:00:00Z"))).toBe(true);
    expect(loadHistory().map((e) => e.id)).toEqual(["b", "a"]);
    const a = getAnalysis("a");
    expect(a?.title).toBe("Seq Scan on orders · 12.5 ms");
    expect(a && displayName(a)).toBe("Seq Scan on orders · 12.5 ms");
    expect(a?.executionTimeMs).toBe(12.5);
    expect(a?.analysis.plan.nodeType).toBe("Seq Scan");
  });

  it("records the finding count and worst severity", () => {
    const finding: Omit<Finding, "severity"> = {
      ruleId: "r", confidence: "HIGH", title: "t", explanation: "e", nodeIds: [], evidence: [], suggestedInvestigation: "s", limitations: "l",
    };
    saveAnalysis(analysis("a", { findings: [{ ...finding, severity: "INFO" }, { ...finding, severity: "WARNING" }] }));
    expect(getAnalysis("a")).toMatchObject({ findingCount: 2, worstSeverity: "WARNING" });
  });

  it("re-saving moves an analysis to the top without duplicating it", () => {
    saveAnalysis(analysis("a"));
    saveAnalysis(analysis("b"));
    saveAnalysis(analysis("a"));
    expect(loadHistory().map((e) => e.id)).toEqual(["a", "b"]);
  });

  it(`keeps only the latest ${MAX_ENTRIES}`, () => {
    for (let i = 0; i < MAX_ENTRIES + 5; i++) saveAnalysis(analysis(`id${i}`));
    const ids = loadHistory().map((e) => e.id);
    expect(ids).toHaveLength(MAX_ENTRIES);
    expect(ids[0]).toBe(`id${MAX_ENTRIES + 4}`);
  });

  it("does not store an analysis too large for the history", () => {
    const huge = analysis("big", { plan: { id: "n0", depth: 0, nodeType: "x".repeat(3_100_000), estimates: {}, details: {}, children: [] } });
    expect(saveAnalysis(huge)).toBe(false);
    expect(getAnalysis("big")).toBeUndefined();
  });

  it("deletes one entry or clears all", () => {
    saveAnalysis(analysis("a"));
    saveAnalysis(analysis("b"));
    deleteAnalysis("a");
    expect(loadHistory().map((e) => e.id)).toEqual(["b"]);
    clearHistory();
    expect(loadHistory()).toEqual([]);
  });

  it("survives corrupted or foreign data in storage", () => {
    localStorage.setItem("dblens.history.v1", "{not json");
    expect(loadHistory()).toEqual([]);
    localStorage.setItem("dblens.history.v1", JSON.stringify([{ nope: true }, 42]));
    expect(loadHistory()).toEqual([]);
  });

  it("keeps a name the user gave, and renaming to blank goes back to the automatic name", () => {
    saveAnalysis(analysis("a"), new Date(), "[]", "  orders by status, before index ");
    expect(displayName(getAnalysis("a")!)).toBe("orders by status, before index");
    expect(renameAnalysis("a", "after index")).toBe(true);
    expect(displayName(getAnalysis("a")!)).toBe("after index");
    renameAnalysis("a", "   ");
    expect(getAnalysis("a")?.name).toBeUndefined();
    expect(displayName(getAnalysis("a")!)).toBe("Seq Scan on orders · 12.5 ms");
    expect(renameAnalysis("missing", "x")).toBe(false);
  });
});
