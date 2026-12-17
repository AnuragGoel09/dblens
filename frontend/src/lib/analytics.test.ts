import { describe, expect, it } from "vitest";
import { analyticsEnabled, counterUrl, countEvent, countPageView, normalizePath, parseCount, validCode } from "./analytics";

describe("analytics", () => {
  it("is off in builds without a GoatCounter code, and then sends nothing", () => {
    expect(analyticsEnabled).toBe(false);
    expect(counterUrl("plan-analyzed")).toBeUndefined();
    window.goatcounter = { count: () => { throw new Error("must not be called"); } };
    expect(() => {
      countPageView("/app/analyze");
      countEvent("plan-analyzed");
    }).not.toThrow();
    delete window.goatcounter;
  });

  it("counts pages without ids, queries or hashes", () => {
    expect(normalizePath("/app/plans/3f2a9c1e-uuid")).toBe("/app/plans/:id");
    expect(normalizePath("/app/plans/3f2a9c1e-uuid/")).toBe("/app/plans/:id");
    expect(normalizePath("/app/analyze?plan=x#top")).toBe("/app/analyze");
    expect(normalizePath("/docs/")).toBe("/docs");
    expect(normalizePath("/")).toBe("/");
  });

  it("reads GoatCounter's count with thousands separators", () => {
    expect(parseCount({ count: "1,240" })).toBe(1240);
    expect(parseCount({ count: "1 240" })).toBe(1240);
    expect(parseCount({ count: 7 })).toBe(7);
    expect(parseCount({})).toBeUndefined();
    expect(parseCount(null)).toBeUndefined();
  });

  it("accepts only site codes that are safe in a URL", () => {
    expect(validCode(" DBLens ")).toBe("dblens");
    expect(validCode("bad code!")).toBeUndefined();
    expect(validCode("x.evil.com/")).toBeUndefined();
    expect(validCode(undefined)).toBeUndefined();
  });
});
