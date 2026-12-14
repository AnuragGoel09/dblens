import { fireEvent, screen } from "@testing-library/react";
import { renderApp } from "../test/renderApp";
import { getApiKey, loadAiSettings } from "../lib/aiSettings";

const STATUS = {
  demoAvailable: true, demoProvider: "Groq", demoModel: "demo-m", demoRemainingToday: 4, demoDailyLimit: 5,
  customEndpointsAllowed: false,
  presets: [
    { id: "GROQ", name: "Groq", requiresKey: true, serverSide: true },
    { id: "GEMINI", name: "Google Gemini", requiresKey: true, serverSide: true },
    { id: "OLLAMA", name: "Ollama", requiresKey: false, serverSide: false },
  ],
};

function mockStatus() {
  vi.spyOn(globalThis, "fetch").mockImplementation(async (url) => {
    const body = String(url).endsWith("/ai/status") ? STATUS : { status: "UP", version: "0.1.0", database: { status: "UP" } };
    return new Response(JSON.stringify(body), { status: 200, headers: { "Content-Type": "application/json" } });
  });
}

describe("SettingsPage", () => {
  it("shows the free demo allowance", async () => {
    mockStatus();
    renderApp("/app/settings");
    expect(await screen.findByText(/4 of 5 explanations left today, via Groq/)).toBeInTheDocument();
  });

  it("lets the user bring their own key, kept in this tab only", async () => {
    mockStatus();
    renderApp("/app/settings");
    fireEvent.click(screen.getByRole("radio", { name: /your own api key/i }));
    expect(loadAiSettings().mode).toBe("own");

    const keyInput = await screen.findByLabelText("API key");
    expect(keyInput).toHaveAttribute("type", "password");
    fireEvent.change(keyInput, { target: { value: "my-test-key" } });
    expect(getApiKey()).toBe("my-test-key");
    expect(localStorage.getItem("dblens.ai.settings.v1")).not.toContain("my-test-key");

    // Providers the server won't call (Ollama on a public server) are not offered here.
    const provider = screen.getByLabelText("Provider");
    expect(provider).toHaveTextContent("Google Gemini");
    expect(provider).not.toHaveTextContent("Ollama");
  });

  it("explains the one-time setup for local Ollama", () => {
    mockStatus();
    renderApp("/app/settings");
    fireEvent.click(screen.getByRole("radio", { name: /ollama on this computer/i }));
    expect(screen.getByText(/OLLAMA_ORIGINS=/)).toBeInTheDocument();
  });
});
