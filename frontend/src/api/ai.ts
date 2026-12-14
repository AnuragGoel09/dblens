import { useQuery } from "@tanstack/react-query";
import { ApiError, apiFetch } from "./client";
import { getApiKey, loadAiSettings, type AiSettings } from "../lib/aiSettings";

export type ScopeType = "PLAN" | "NODE" | "FINDING" | "RECOMMENDATION";

export interface ExplainScope {
  type: ScopeType;
  nodeId?: string;
  findingIndex?: number;
  recommendationIndex?: number;
}

export interface Statement {
  text: string;
  nodeIds: string[];
  /** Every number in the text was found in the plan. */
  verified: boolean;
  unverifiedNumbers: string[];
}

/** A checked AI explanation. Numbers are verified against the plan; names are restored. */
export interface Explanation {
  summary: string;
  facts: Statement[];
  hypotheses: Statement[];
  nextSteps: string[];
  structured: boolean;
  anonymized: boolean;
  verification: { allNumbersVerified: boolean; unverifiedNumbers: string[]; unknownNodeIds: string[] };
  provider: string;
  model?: string;
}

export interface PresetInfo {
  id: string;
  name: string;
  baseUrl?: string;
  requiresKey: boolean;
  /** Whether this server will call the provider on the user's behalf. */
  serverSide: boolean;
}

export interface AiStatus {
  demoAvailable: boolean;
  demoProvider?: string;
  demoModel?: string;
  demoRemainingToday: number;
  demoDailyLimit: number;
  customEndpointsAllowed: boolean;
  presets: PresetInfo[];
}

interface ChatMessage {
  role: string;
  content: string;
}

export function useAiStatus() {
  return useQuery({ queryKey: ["ai-status"], queryFn: () => apiFetch<AiStatus>("/ai/status"), staleTime: 30_000 });
}

export interface ExplainInput {
  planInput: string;
  scope: ExplainScope;
  question?: string;
}

/** Runs an explanation with the user's current settings: free demo, own key, or local Ollama via the browser. */
export async function explain(input: ExplainInput, settings: AiSettings = loadAiSettings()): Promise<Explanation> {
  const base = { plan: input.planInput, scope: input.scope, question: input.question || undefined };

  if (settings.mode === "ollama-browser") return explainWithLocalOllama(input, settings);

  if (settings.mode === "own") {
    return post<Explanation>("/plans/explain", {
      ...base,
      anonymize: settings.anonymize,
      provider: {
        preset: settings.preset,
        model: settings.model,
        apiKey: getApiKey() || undefined,
        baseUrl: settings.baseUrl || undefined,
      },
    });
  }
  return post<Explanation>("/plans/explain", { ...base, anonymize: true });
}

/**
 * The user's Ollama runs on their own computer, which the server can't reach. So the server prepares the
 * prompt, the browser sends it to Ollama directly, and the server verifies the answer.
 */
async function explainWithLocalOllama(input: ExplainInput, settings: AiSettings): Promise<Explanation> {
  const base = { plan: input.planInput, scope: input.scope, question: input.question || undefined, anonymize: settings.anonymize };
  const prepared = await post<{ messages: ChatMessage[] }>("/plans/explain/prepare", base);

  let answer: string;
  try {
    const response = await fetch(`${settings.ollamaUrl.replace(/\/+$/, "")}/v1/chat/completions`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        model: settings.ollamaModel,
        messages: prepared.messages,
        temperature: 0.2,
        response_format: { type: "json_object" },
        stream: false,
      }),
    });
    if (!response.ok) throw new Error(`Ollama answered HTTP ${response.status}`);
    const json = (await response.json()) as { choices?: { message?: { content?: string } }[] };
    answer = json.choices?.[0]?.message?.content ?? "";
  } catch {
    throw new ApiError({
      status: 0,
      code: "OLLAMA_UNREACHABLE",
      title: "Couldn't reach Ollama on your computer",
      detail: `Check that Ollama is running at ${settings.ollamaUrl}, that the model "${settings.ollamaModel}" is pulled, and that Ollama allows this site (set OLLAMA_ORIGINS to include ${window.location.origin}).`,
    });
  }
  return post<Explanation>("/plans/explain/complete", { ...base, answer, model: settings.ollamaModel });
}

/** Lists the models a provider offers, using the key in this session. */
export async function listModels(settings: AiSettings): Promise<string[]> {
  if (settings.mode === "ollama-browser") {
    const response = await fetch(`${settings.ollamaUrl.replace(/\/+$/, "")}/api/tags`);
    if (!response.ok) throw new Error(`Ollama answered HTTP ${response.status}`);
    const json = (await response.json()) as { models?: { name: string }[] };
    return (json.models ?? []).map((m) => m.name).sort();
  }
  const result = await post<{ models: string[] }>("/ai/models", {
    provider: { preset: settings.preset, apiKey: getApiKey() || undefined, baseUrl: settings.baseUrl || undefined },
  });
  return result.models;
}

function post<T>(path: string, body: unknown): Promise<T> {
  return apiFetch<T>(path, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify(body),
  });
}
