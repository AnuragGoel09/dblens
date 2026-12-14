import { fireEvent, render, screen, within } from "@testing-library/react";
import { MemoryRouter } from "react-router";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import AskPlanPanel from "./AskPlanPanel";
import { DEFAULT_AI_SETTINGS, saveAiSettings } from "../lib/aiSettings";
import type { AgentAnswer } from "../api/ai";

const STATUS = { demoAvailable: true, demoProvider: "Groq", demoModel: "m", demoRemainingToday: 4, demoDailyLimit: 5, customEndpointsAllowed: false, presets: [] };

const ANSWER: AgentAnswer = {
  answer: "The scan on orders (n1) removes 196,000 rows and takes 8.6 ms of 13 ms.",
  answerVerified: false,
  nodeIds: ["n1"],
  hypotheses: [{ text: "status may lack an index.", nodeIds: [], verified: true, unverifiedNumbers: [] }],
  followUps: ["Would an index on status help?"],
  lookups: ["Looked at operation n1", "Read index recommendations"],
  structured: true,
  anonymized: true,
  verification: { allNumbersVerified: false, unverifiedNumbers: ["13 ms"], unknownNodeIds: [] },
  provider: "Groq (DBLens demo)",
  model: "openai/gpt-oss-120b",
};

const json = (body: unknown, status = 200) =>
  new Response(JSON.stringify(body), { status, headers: { "Content-Type": "application/json" } });

function mockApi() {
  return vi.spyOn(globalThis, "fetch").mockImplementation(async (url) => {
    if (String(url).endsWith("/ai/status")) return json(STATUS);
    if (String(url).endsWith("/plans/ask")) return json(ANSWER);
    return json({}, 404);
  });
}

function renderPanel() {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return render(
    <QueryClientProvider client={client}>
      <MemoryRouter>
        <AskPlanPanel planInput="[]" nodeLabels={{ n1: "Seq Scan on orders" }} />
      </MemoryRouter>
    </QueryClientProvider>,
  );
}

/** Buttons stay disabled until the AI status has loaded, so wait before clicking. */
async function clickWhenEnabled(name: string | RegExp) {
  const button = await screen.findByRole("button", { name });
  await vi.waitFor(() => expect(button).toBeEnabled());
  fireEvent.click(button);
}

function askBodies(spy: ReturnType<typeof mockApi>) {
  return spy.mock.calls
    .filter((c) => String(c[0]).endsWith("/plans/ask"))
    .map((c) => JSON.parse(String((c[1] as RequestInit).body)));
}

describe("AskPlanPanel", () => {
  it("asks a starter question and shows a checked answer with what the AI looked at", async () => {
    const spy = mockApi();
    renderPanel();
    await clickWhenEnabled("Why is this query slow?");

    const answer = await screen.findByTestId("agent-answer");
    expect(answer).toHaveTextContent("removes 196,000 rows");
    expect(within(answer).getByRole("alert")).toHaveTextContent("Not found in your plan: 13 ms");
    expect(within(answer).getByText("Seq Scan on orders")).toBeInTheDocument();
    expect(within(answer).getByText(/Looked at 2 things in the plan/)).toBeInTheDocument();
    expect(within(answer).getByText("status may lack an index.")).toBeInTheDocument();
    expect(within(answer).getByText(/anonymized before sending/)).toBeInTheDocument();

    const [body] = askBodies(spy);
    expect(body).toMatchObject({ plan: "[]", question: "Why is this query slow?", history: [], anonymize: true });
    expect(body.provider).toBeUndefined();
  });

  it("sends earlier turns back with a follow-up", async () => {
    const spy = mockApi();
    renderPanel();
    await clickWhenEnabled("Why is this query slow?");
    await clickWhenEnabled(/Would an index on status help\?/);
    await vi.waitFor(() => expect(screen.getAllByTestId("agent-answer")).toHaveLength(2));

    const bodies = askBodies(spy);
    expect(bodies[1].question).toBe("Would an index on status help?");
    expect(bodies[1].history).toEqual([
      { role: "user", content: "Why is this query slow?" },
      { role: "assistant", content: ANSWER.answer },
    ]);
  });

  it("explains that browser-side Ollama can't run the lookups", async () => {
    saveAiSettings({ ...DEFAULT_AI_SETTINGS, mode: "ollama-browser", ollamaModel: "llama3.2" });
    mockApi();
    renderPanel();
    expect(await screen.findByText(/needs a model the server can call/)).toBeInTheDocument();
    expect(screen.getByLabelText("Question about the plan")).toBeDisabled();
  });
});
