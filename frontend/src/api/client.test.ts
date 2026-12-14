import { ApiError, apiFetch } from "./client";
import { fetchHealth } from "./health";
import { mockFetchJson } from "../test/renderApp";

describe("apiFetch", () => {
  it("returns parsed JSON on success and calls the versioned path", async () => {
    const spy = mockFetchJson(200, { ok: true });
    await expect(apiFetch("/thing")).resolves.toEqual({ ok: true });
    expect(spy).toHaveBeenCalledWith("/api/v1/thing", expect.anything());
  });

  it("turns Problem Details into ApiError", async () => {
    mockFetchJson(413, { status: 413, code: "PAYLOAD_TOO_LARGE", detail: "Too big" });
    const error = await apiFetch("/x").catch((e: unknown) => e);
    expect(error).toBeInstanceOf(ApiError);
    expect((error as ApiError).problem.code).toBe("PAYLOAD_TOO_LARGE");
    expect((error as ApiError).message).toBe("Too big");
  });

  it("handles non-JSON error bodies", async () => {
    vi.spyOn(globalThis, "fetch").mockResolvedValue(new Response("Bad Gateway", { status: 502 }));
    const error = await apiFetch("/x").catch((e: unknown) => e);
    expect((error as ApiError).problem.status).toBe(502);
  });
});

describe("fetchHealth", () => {
  it("treats a 503 health report as a valid degraded report", async () => {
    mockFetchJson(503, { status: "DOWN", version: "1", database: { status: "DOWN" } });
    await expect(fetchHealth()).resolves.toMatchObject({ status: "DOWN", database: { status: "DOWN" } });
  });

  it("rethrows other errors", async () => {
    mockFetchJson(500, { status: 500, code: "INTERNAL_ERROR" });
    await expect(fetchHealth()).rejects.toBeInstanceOf(ApiError);
  });
});
