import { useQuery } from "@tanstack/react-query";
import { ApiError, apiFetch } from "./client";
import { getApiKey, loadAiSettings, type AiSettings } from "../lib/aiSettings";
import { EVENTS, counted } from "../lib/analytics";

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
async function explainUncounted(input: ExplainInput, settings: AiSettings = loadAiSettings()): Promise<Explanation> {
  const base = { plan: input.planInput, scope: input.scope, question: input.question || undefined };

  if (settings.mode === "ollama-browser") return explainWithLocalOllama(input, settings);

  return post<Explanation>("/plans/explain", { ...base, ...providerFields(settings) });
}

/**
 * The user's Ollama runs on their own computer, which the server can't reach. So the server prepares the
 * prompt, the browser sends it to Ollama directly, and the server verifies the answer.
 */
async function explainWithLocalOllama(input: ExplainInput, settings: AiSettings): Promise<Explanation> {
  const base = { plan: input.planInput, scope: input.scope, question: input.question || undefined, anonymize: settings.anonymize };
  const prepared = await post<{ messages: ChatMessage[] }>("/plans/explain/prepare", base);
  const answer = await completeWithLocalOllama(prepared.messages, settings);
  return post<Explanation>("/plans/explain/complete", { ...base, answer, model: settings.ollamaModel });
}

/** Sends prepared messages to the user's own Ollama, straight from the browser. */
async function completeWithLocalOllama(messages: ChatMessage[], settings: AiSettings): Promise<string> {
  try {
    const response = await fetch(`${settings.ollamaUrl.replace(/\/+$/, "")}/v1/chat/completions`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        model: settings.ollamaModel,
        messages,
        temperature: 0.2,
        response_format: { type: "json_object" },
        stream: false,
      }),
    });
    if (!response.ok) throw new Error(`Ollama answered HTTP ${response.status}`);
    const json = (await response.json()) as { choices?: { message?: { content?: string } }[] };
    return json.choices?.[0]?.message?.content ?? "";
  } catch {
    throw new ApiError({
      status: 0,
      code: "OLLAMA_UNREACHABLE",
      title: "Couldn't reach Ollama on your computer",
      detail: `Check that Ollama is running at ${settings.ollamaUrl}, that the model "${settings.ollamaModel}" is pulled, and that Ollama allows this site (set OLLAMA_ORIGINS to include ${window.location.origin}).`,
    });
  }
}

/** The provider part of a request in "own key" mode; omitted for the free demo (which always anonymizes). */
function providerFields(settings: AiSettings) {
  if (settings.mode !== "own") return { anonymize: true };
  return {
    anonymize: settings.anonymize,
    provider: {
      preset: settings.preset,
      model: settings.model,
      apiKey: getApiKey() || undefined,
      baseUrl: settings.baseUrl || undefined,
    },
  };
}

// ---- Ask the plan ----

export interface ChatTurn {
  role: "user" | "assistant";
  content: string;
}

/** The agent's checked answer. Lookups list what it looked at in the plan, with real names. */
export interface AgentAnswer {
  answer: string;
  answerVerified: boolean;
  nodeIds: string[];
  hypotheses: Statement[];
  followUps: string[];
  lookups: string[];
  structured: boolean;
  anonymized: boolean;
  verification: Explanation["verification"];
  provider: string;
  model?: string;
}

export interface AskInput {
  planInput: string;
  question: string;
  /** Earlier turns, oldest first. The server keeps no conversation. */
  history: ChatTurn[];
}

/**
 * Asks a question the model answers by looking things up in the plan. Needs a model the server can call
 * (the demo, your own key, or Ollama the server can reach), because the lookups run on the server.
 */
async function askPlanUncounted(input: AskInput, settings: AiSettings = loadAiSettings()): Promise<AgentAnswer> {
  if (settings.mode === "ollama-browser") {
    throw new ApiError({
      status: 0,
      code: "ASK_NEEDS_SERVER_MODEL",
      title: "Ask the plan isn't available with Ollama in your browser",
      detail: "Its lookups run on the server, which can't reach your computer. Use the free demo or your own key in Settings, or use Explain and Second opinion, which work with local Ollama.",
    });
  }
  return post<AgentAnswer>("/plans/ask", {
    plan: input.planInput,
    question: input.question,
    history: input.history,
    ...providerFields(settings),
  });
}

// ---- Second opinion ----

export type ColumnStatus = "ON_TABLE" | "OTHER_TABLE" | "NOT_IN_PLAN";

export interface CheckedColumn {
  name: string;
  status: ColumnStatus;
}

export interface IndexSuggestion {
  table: string;
  tableKnown: boolean;
  columns: CheckedColumn[];
  include: CheckedColumn[];
  /** Built by DBLens only when every name is confirmed by the plan. Never executed. */
  sql?: string;
  checked: boolean;
}

export interface Review {
  summary: string;
  findings: { index: number; verdict: "agree" | "disagree" | "unsure"; priority?: number; reason: string; verified: boolean; unverifiedNumbers: string[] }[];
  indexes: { index: number; verdict: "keep" | "change" | "skip"; reason: string; verified: boolean; unverifiedNumbers: string[]; suggestion?: IndexSuggestion }[];
  missed: Statement[];
  structured: boolean;
  anonymized: boolean;
  verification: Explanation["verification"];
  provider: string;
  model?: string;
}

/** An AI second opinion on the rule-based findings and index recommendations, checked against the plan. */
async function reviewPlanUncounted(planInput: string, settings: AiSettings = loadAiSettings()): Promise<Review> {
  if (settings.mode === "ollama-browser") {
    const base = { plan: planInput, anonymize: settings.anonymize };
    const prepared = await post<{ messages: ChatMessage[] }>("/plans/review/prepare", base);
    const answer = await completeWithLocalOllama(prepared.messages, settings);
    return post<Review>("/plans/review/complete", { ...base, answer, model: settings.ollamaModel });
  }
  return post<Review>("/plans/review", { plan: planInput, ...providerFields(settings) });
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

// ---- Comparison summary ----

export interface ExplainComparisonInput {
  before: string;
  after: string;
  question?: string;
}

/**
 * An AI explanation of what changed between two plans, checked against both. Operation ids in the answer are
 * prefixed: "b3" is n3 in the before plan, "a3" in the after plan.
 */
async function explainComparisonUncounted(input: ExplainComparisonInput, settings: AiSettings = loadAiSettings()): Promise<Explanation> {
  const base = { before: input.before, after: input.after, question: input.question || undefined };
  if (settings.mode === "ollama-browser") {
    const local = { ...base, anonymize: settings.anonymize };
    const prepared = await post<{ messages: ChatMessage[] }>("/plans/compare/explain/prepare", local);
    const answer = await completeWithLocalOllama(prepared.messages, settings);
    return post<Explanation>("/plans/compare/explain/complete", { ...local, answer, model: settings.ollamaModel });
  }
  return post<Explanation>("/plans/compare/explain", { ...base, ...providerFields(settings) });
}

// The public AI functions, counted as "ai-used" when they succeed (see lib/analytics.ts).
export function explain(input: ExplainInput, settings: AiSettings = loadAiSettings()): Promise<Explanation> {
  return explainUncounted(input, settings).then(counted<Explanation>(EVENTS.aiUsed));
}

export function askPlan(input: AskInput, settings: AiSettings = loadAiSettings()): Promise<AgentAnswer> {
  return askPlanUncounted(input, settings).then(counted<AgentAnswer>(EVENTS.aiUsed));
}

export function reviewPlan(planInput: string, settings: AiSettings = loadAiSettings()): Promise<Review> {
  return reviewPlanUncounted(planInput, settings).then(counted<Review>(EVENTS.aiUsed));
}

export function explainComparison(input: ExplainComparisonInput, settings: AiSettings = loadAiSettings()): Promise<Explanation> {
  return explainComparisonUncounted(input, settings).then(counted<Explanation>(EVENTS.aiUsed));
}
