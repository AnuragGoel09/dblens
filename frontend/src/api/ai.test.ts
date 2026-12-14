import { explain } from "./ai";
import { DEFAULT_AI_SETTINGS, setApiKey } from "../lib/aiSettings";

const EXPLANATION = {
  summary: "s", facts: [], hypotheses: [], nextSteps: [], structured: true, anonymized: true,
  verification: { allNumbersVerified: true, unverifiedNumbers: [], unknownNodeIds: [] }, provider: "p",
};

const json = (body: unknown, status = 200) =>
  new Response(JSON.stringify(body), { status, headers: { "Content-Type": "application/json" } });

function requestBody(spy: { mock: { calls: unknown[][] } }, index: number) {
  const init = spy.mock.calls[index]?.[1] as RequestInit | undefined;
  return JSON.parse(String(init?.body));
}

describe("explain", () => {
  it("uses the free demo without sending any provider or key", async () => {
    const spy = vi.spyOn(globalThis, "fetch").mockResolvedValue(json(EXPLANATION));
    await explain({ planInput: "[]", scope: { type: "PLAN" } }, DEFAULT_AI_SETTINGS);
    expect(spy.mock.calls[0]?.[0]).toBe("/api/v1/plans/explain");
    const body = requestBody(spy, 0);
    expect(body.provider).toBeUndefined();
    expect(body.anonymize).toBe(true);
  });

  it("sends the user's provider and session key with their anonymize choice", async () => {
    setApiKey("session-key-test");
    const spy = vi.spyOn(globalThis, "fetch").mockResolvedValue(json(EXPLANATION));
    await explain(
      { planInput: "[]", scope: { type: "NODE", nodeId: "n1" }, question: "why?" },
      { ...DEFAULT_AI_SETTINGS, mode: "own", preset: "GEMINI", model: "g1", anonymize: false },
    );
    const body = requestBody(spy, 0);
    expect(body.provider).toEqual({ preset: "GEMINI", model: "g1", apiKey: "session-key-test" });
    expect(body.anonymize).toBe(false);
    expect(body.scope).toEqual({ type: "NODE", nodeId: "n1" });
    expect(body.question).toBe("why?");
  });

  it("sends recommendation scopes by index", async () => {
    const spy = vi.spyOn(globalThis, "fetch").mockResolvedValue(json(EXPLANATION));
    await explain({ planInput: "[]", scope: { type: "RECOMMENDATION", recommendationIndex: 0 } }, DEFAULT_AI_SETTINGS);
    expect(requestBody(spy, 0).scope).toEqual({ type: "RECOMMENDATION", recommendationIndex: 0 });
  });

  it("talks to local Ollama from the browser and lets the server verify the answer", async () => {
    const spy = vi.spyOn(globalThis, "fetch")
      .mockResolvedValueOnce(json({ messages: [{ role: "system", content: "rules" }, { role: "user", content: "ctx" }] }))
      .mockResolvedValueOnce(json({ choices: [{ message: { content: "{\"summary\":\"local\"}" } }] }))
      .mockResolvedValueOnce(json(EXPLANATION));
    await explain(
      { planInput: "[]", scope: { type: "PLAN" } },
      { ...DEFAULT_AI_SETTINGS, mode: "ollama-browser", ollamaModel: "llama3.2", anonymize: false },
    );
    expect(spy.mock.calls.map((c) => c[0])).toEqual([
      "/api/v1/plans/explain/prepare",
      "http://localhost:11434/v1/chat/completions",
      "/api/v1/plans/explain/complete",
    ]);
    expect(requestBody(spy, 1)).toMatchObject({ model: "llama3.2", stream: false });
    expect(requestBody(spy, 2)).toMatchObject({ answer: "{\"summary\":\"local\"}", model: "llama3.2" });
  });

  it("explains how to fix an unreachable local Ollama", async () => {
    vi.spyOn(globalThis, "fetch")
      .mockResolvedValueOnce(json({ messages: [] }))
      .mockRejectedValueOnce(new TypeError("Failed to fetch"));
    await expect(
      explain({ planInput: "[]", scope: { type: "PLAN" } }, { ...DEFAULT_AI_SETTINGS, mode: "ollama-browser", ollamaModel: "m" }),
    ).rejects.toMatchObject({ problem: { code: "OLLAMA_UNREACHABLE" } });
  });
});
