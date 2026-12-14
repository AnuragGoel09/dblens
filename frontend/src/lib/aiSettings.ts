/**
 * The user's AI settings. Non-secret choices are remembered in localStorage; an API key is kept only in
 * sessionStorage (cleared when the tab closes) and is never sent anywhere except with an explain request.
 * Storage can be unavailable, so every access is guarded.
 */

export type AiMode = "demo" | "own" | "ollama-browser";
export type ProviderPresetId = "GROQ" | "OPENAI" | "GEMINI" | "OLLAMA" | "CUSTOM";

export interface AiSettings {
  mode: AiMode;
  preset: ProviderPresetId;
  model: string;
  /** Only for OLLAMA/CUSTOM presets on servers that allow custom endpoints. */
  baseUrl: string;
  /** Replace names and literal values before sending to a cloud model. Always on for the demo. */
  anonymize: boolean;
  ollamaUrl: string;
  ollamaModel: string;
}

export const DEFAULT_AI_SETTINGS: AiSettings = {
  mode: "demo",
  preset: "GROQ",
  model: "",
  baseUrl: "",
  anonymize: true,
  ollamaUrl: "http://localhost:11434",
  ollamaModel: "",
};

const SETTINGS_KEY = "dblens.ai.settings.v1";
const API_KEY = "dblens.ai.key";

export function loadAiSettings(): AiSettings {
  try {
    const raw = localStorage.getItem(SETTINGS_KEY);
    if (!raw) return { ...DEFAULT_AI_SETTINGS };
    const parsed = JSON.parse(raw) as Partial<AiSettings>;
    return { ...DEFAULT_AI_SETTINGS, ...pickKnown(parsed) };
  } catch {
    return { ...DEFAULT_AI_SETTINGS };
  }
}

export function saveAiSettings(settings: AiSettings): void {
  try {
    localStorage.setItem(SETTINGS_KEY, JSON.stringify(settings));
  } catch {
    // Storage unavailable: settings last for this page only.
  }
}

export function getApiKey(): string {
  try {
    return sessionStorage.getItem(API_KEY) ?? "";
  } catch {
    return "";
  }
}

export function setApiKey(key: string): void {
  try {
    if (key) sessionStorage.setItem(API_KEY, key);
    else sessionStorage.removeItem(API_KEY);
  } catch {
    // Storage unavailable: the key can't be kept between requests.
  }
}

/** What is still missing before an explanation can be requested, or undefined if ready. */
export function missingSetup(settings: AiSettings, apiKey: string, demoAvailable: boolean): string | undefined {
  switch (settings.mode) {
    case "demo":
      return demoAvailable ? undefined : "The free demo isn't available on this server. Add your own API key in Settings.";
    case "own":
      if (settings.preset !== "OLLAMA" && settings.preset !== "CUSTOM" && !apiKey) return "Add your API key in Settings.";
      if (!settings.model) return "Choose a model in Settings.";
      return undefined;
    case "ollama-browser":
      return settings.ollamaModel ? undefined : "Choose your Ollama model in Settings.";
  }
}

const KNOWN_KEYS = Object.keys(DEFAULT_AI_SETTINGS) as (keyof AiSettings)[];

function pickKnown(value: Partial<AiSettings>): Partial<AiSettings> {
  const out: Partial<AiSettings> = {};
  for (const key of KNOWN_KEYS) {
    const v = value[key];
    if (v !== undefined && typeof v === typeof DEFAULT_AI_SETTINGS[key]) {
      (out as Record<string, unknown>)[key] = v;
    }
  }
  return out;
}
