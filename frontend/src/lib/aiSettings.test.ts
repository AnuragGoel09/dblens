import { DEFAULT_AI_SETTINGS, getApiKey, loadAiSettings, missingSetup, saveAiSettings, setApiKey } from "./aiSettings";

describe("aiSettings", () => {
  it("defaults to the free demo with anonymization on", () => {
    expect(loadAiSettings()).toEqual(DEFAULT_AI_SETTINGS);
    expect(DEFAULT_AI_SETTINGS.mode).toBe("demo");
    expect(DEFAULT_AI_SETTINGS.anonymize).toBe(true);
  });

  it("remembers non-secret settings and ignores unknown or mistyped fields", () => {
    saveAiSettings({ ...DEFAULT_AI_SETTINGS, mode: "own", preset: "GEMINI", model: "m1" });
    expect(loadAiSettings()).toMatchObject({ mode: "own", preset: "GEMINI", model: "m1" });
    localStorage.setItem("dblens.ai.settings.v1", JSON.stringify({ mode: "own", anonymize: "yes", evil: 1 }));
    const loaded = loadAiSettings() as unknown as Record<string, unknown>;
    expect(loaded.anonymize).toBe(true);
    expect(loaded.evil).toBeUndefined();
  });

  it("keeps the API key in session storage only, never in local storage", () => {
    setApiKey("secret-test-key");
    expect(getApiKey()).toBe("secret-test-key");
    expect(sessionStorage.getItem("dblens.ai.key")).toBe("secret-test-key");
    saveAiSettings(loadAiSettings());
    expect(JSON.stringify(localStorage.getItem("dblens.ai.settings.v1"))).not.toContain("secret-test-key");
    setApiKey("");
    expect(getApiKey()).toBe("");
  });

  it("explains what is missing before an explanation can run", () => {
    expect(missingSetup(DEFAULT_AI_SETTINGS, "", true)).toBeUndefined();
    expect(missingSetup(DEFAULT_AI_SETTINGS, "", false)).toContain("free demo");
    const own = { ...DEFAULT_AI_SETTINGS, mode: "own" as const };
    expect(missingSetup(own, "", true)).toContain("API key");
    expect(missingSetup({ ...own, model: "" }, "k", true)).toContain("model");
    expect(missingSetup({ ...own, model: "m" }, "k", true)).toBeUndefined();
    expect(missingSetup({ ...DEFAULT_AI_SETTINGS, mode: "ollama-browser" }, "", false)).toContain("Ollama model");
  });

  it("survives corrupted storage", () => {
    localStorage.setItem("dblens.ai.settings.v1", "{broken");
    expect(loadAiSettings()).toEqual(DEFAULT_AI_SETTINGS);
  });
});
