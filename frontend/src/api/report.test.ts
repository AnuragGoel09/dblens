import { analysisReport, comparisonReport } from "./report";
import { ApiError } from "./client";

function body(spy: { mock: { calls: unknown[][] } }, i = 0) {
  return JSON.parse(String((spy.mock.calls[i]?.[1] as RequestInit).body));
}

describe("reports", () => {
  it("asks for an analysis report and returns the Markdown text", async () => {
    const spy = vi.spyOn(globalThis, "fetch").mockResolvedValue(new Response("## Report\n", { status: 200, headers: { "Content-Type": "text/markdown" } }));
    await expect(analysisReport("[]", { title: "pending orders", anonymize: true })).resolves.toBe("## Report\n");
    expect(spy.mock.calls[0]?.[0]).toBe("/api/v1/plans/report");
    expect(body(spy)).toEqual({ plan: "[]", title: "pending orders", anonymize: true });
  });

  it("asks for a comparison report", async () => {
    const spy = vi.spyOn(globalThis, "fetch").mockResolvedValue(new Response("## Cmp", { status: 200 }));
    await comparisonReport("[1]", "[2]");
    expect(spy.mock.calls[0]?.[0]).toBe("/api/v1/plans/compare/report");
    expect(body(spy)).toEqual({ before: "[1]", after: "[2]", anonymize: false });
  });

  it("turns Problem Details into an ApiError", async () => {
    vi.spyOn(globalThis, "fetch").mockResolvedValue(new Response(JSON.stringify({ status: 422, title: "Unreadable execution plan", detail: "Not a plan", code: "UNPARSEABLE_PLAN" }), { status: 422, headers: { "Content-Type": "application/problem+json" } }));
    const error = await analysisReport("x").catch((e: unknown) => e);
    expect(error).toBeInstanceOf(ApiError);
    expect((error as ApiError).problem.code).toBe("UNPARSEABLE_PLAN");
  });
});
