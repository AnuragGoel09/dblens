import { useState, type ReactNode } from "react";
import { Bot, Cloud, KeyRound, Laptop, Loader2, ShieldCheck } from "lucide-react";
import PageHeader from "../components/PageHeader";
import { listModels, useAiStatus } from "../api/ai";
import { ApiError } from "../api/client";
import {
  getApiKey,
  loadAiSettings,
  saveAiSettings,
  setApiKey,
  type AiMode,
  type AiSettings,
  type ProviderPresetId,
} from "../lib/aiSettings";

const KEY_LINKS: Partial<Record<ProviderPresetId, string>> = {
  GROQ: "https://console.groq.com/keys",
  GEMINI: "https://aistudio.google.com/apikey",
  OPENAI: "https://platform.openai.com/api-keys",
};

export default function SettingsPage() {
  const status = useAiStatus();
  const [settings, setSettings] = useState<AiSettings>(() => loadAiSettings());
  const [key, setKey] = useState(() => getApiKey());
  const [models, setModels] = useState<string[]>([]);
  const [modelsError, setModelsError] = useState<string>();
  const [loadingModels, setLoadingModels] = useState(false);

  const update = (patch: Partial<AiSettings>) => {
    const next = { ...settings, ...patch };
    setSettings(next);
    saveAiSettings(next);
    if (patch.mode || patch.preset) {
      setModels([]);
      setModelsError(undefined);
    }
  };

  const updateKey = (value: string) => {
    setKey(value);
    setApiKey(value.trim());
  };

  const loadModels = async () => {
    setLoadingModels(true);
    setModelsError(undefined);
    try {
      setModels(await listModels(settings));
    } catch (e) {
      setModelsError(e instanceof ApiError ? e.message : "Couldn't load the model list.");
    } finally {
      setLoadingModels(false);
    }
  };

  // Only providers this server will call (Ollama/custom appear only on self-hosted servers that allow them).
  const serverPresets = (status.data?.presets ?? []).filter((p) => p.serverSide);
  const presetInfo = status.data?.presets.find((p) => p.id === settings.preset);
  const needsBaseUrl = settings.preset === "CUSTOM" || settings.preset === "OLLAMA";

  return (
    <>
      <PageHeader
        title="Settings"
        description="AI explanations are optional. Parsing, findings, index suggestions and the graph never need an AI provider."
      />

      <section className="card max-w-3xl space-y-5 p-5" aria-labelledby="ai-heading">
        <h2 id="ai-heading" className="flex items-center gap-2 text-base font-semibold text-white">
          <Bot className="h-4 w-4 text-accent-purple" aria-hidden="true" /> AI provider
        </h2>

        <fieldset className="grid gap-3 sm:grid-cols-3">
          <legend className="sr-only">How DBLens reaches an AI model</legend>
          <ModeCard
            mode="demo"
            current={settings.mode}
            onSelect={(mode) => update({ mode })}
            icon={<Cloud className="h-4 w-4" />}
            title="Free demo"
            disabled={status.data !== undefined && !status.data.demoAvailable}
            description={
              status.data?.demoAvailable
                ? `${status.data.demoRemainingToday} of ${status.data.demoDailyLimit} explanations left today, via ${status.data.demoProvider}. Always anonymized.`
                : "Not offered on this server."
            }
          />
          <ModeCard
            mode="own"
            current={settings.mode}
            onSelect={(mode) => update({ mode })}
            icon={<KeyRound className="h-4 w-4" />}
            title="Your own API key"
            description="Groq, Gemini or OpenAI with your key. No daily limit beyond your provider's."
          />
          <ModeCard
            mode="ollama-browser"
            current={settings.mode}
            onSelect={(mode) => update({ mode })}
            icon={<Laptop className="h-4 w-4" />}
            title="Ollama on this computer"
            description="Free and private: your browser talks to your local model directly."
          />
        </fieldset>

        {settings.mode === "own" && (
          <div className="space-y-4">
            <Field label="Provider" htmlFor="ai-provider">
              <select
                id="ai-provider"
                value={settings.preset}
                onChange={(e) => update({ preset: e.target.value as ProviderPresetId, model: "" })}
                className="input"
              >
                {(serverPresets.length > 0 ? serverPresets : FALLBACK_PRESETS).map((p) => (
                  <option key={p.id} value={p.id}>{p.name}</option>
                ))}
              </select>
            </Field>

            {presetInfo?.requiresKey !== false && settings.preset !== "OLLAMA" && settings.preset !== "CUSTOM" && (
              <Field
                label="API key"
                htmlFor="ai-key"
                hint={
                  <>
                    Kept only in this browser tab (cleared when you close it), sent with each explain request and never
                    stored by DBLens.{" "}
                    {KEY_LINKS[settings.preset] && (
                      <a href={KEY_LINKS[settings.preset]} target="_blank" rel="noreferrer" className="text-violet-300 hover:underline">
                        Get a key
                      </a>
                    )}
                  </>
                }
              >
                <input
                  id="ai-key"
                  type="password"
                  autoComplete="off"
                  value={key}
                  onChange={(e) => updateKey(e.target.value)}
                  placeholder="Paste your API key"
                  className="input"
                />
              </Field>
            )}

            {needsBaseUrl && (
              <Field label="Endpoint base URL" htmlFor="ai-base-url" hint="An OpenAI-compatible API, e.g. http://host.docker.internal:11434/v1 for Ollama next to a self-hosted DBLens.">
                <input id="ai-base-url" value={settings.baseUrl} onChange={(e) => update({ baseUrl: e.target.value })} className="input" />
              </Field>
            )}

            <ModelField
              value={settings.model}
              onChange={(model) => update({ model })}
              models={models}
              loading={loadingModels}
              error={modelsError}
              onLoad={loadModels}
              canLoad={Boolean(key) || needsBaseUrl}
            />

            <label className="flex items-start gap-2 text-sm text-slate-300">
              <input type="checkbox" checked={settings.anonymize} onChange={(e) => update({ anonymize: e.target.checked })} className="mt-1" />
              <span>
                Anonymize before sending (recommended)
                <span className="block text-xs text-slate-500">
                  Table, column and index names and literal values are replaced with placeholders like table_1 and restored
                  in the answer, so your schema doesn't leave DBLens.
                </span>
              </span>
            </label>
          </div>
        )}

        {settings.mode === "ollama-browser" && (
          <div className="space-y-4">
            <Field label="Ollama URL" htmlFor="ollama-url">
              <input id="ollama-url" value={settings.ollamaUrl} onChange={(e) => update({ ollamaUrl: e.target.value })} className="input" />
            </Field>
            <ModelField
              value={settings.ollamaModel}
              onChange={(ollamaModel) => update({ ollamaModel })}
              models={models}
              loading={loadingModels}
              error={modelsError}
              onLoad={loadModels}
              canLoad
            />
            <div className="rounded-lg border border-white/8 bg-navy-950 p-3 text-xs text-slate-400">
              <p className="mb-1 font-medium text-slate-300">One-time setup</p>
              <p>
                Install Ollama, pull a model (for example <code>ollama pull llama3.2</code>), and allow this site to call it:
              </p>
              <pre className="mt-2 overflow-x-auto font-mono text-slate-300">
                <code>OLLAMA_ORIGINS={typeof window !== "undefined" ? window.location.origin : "http://localhost:8088"} ollama serve</code>
              </pre>
            </div>
          </div>
        )}

        <p className="flex items-start gap-2 border-t border-white/8 pt-4 text-xs text-slate-500">
          <ShieldCheck className="mt-0.5 h-3.5 w-3.5 shrink-0" aria-hidden="true" />
          Execution plans can reveal table and column names. Cloud providers receive the plan details needed for the
          explanation (anonymized by default; always for the free demo). AI answers are checked against your plan, and any
          number that isn't in it is flagged. DBLens never runs SQL from an answer.
        </p>
      </section>
    </>
  );
}

const FALLBACK_PRESETS = [
  { id: "GROQ", name: "Groq" },
  { id: "GEMINI", name: "Google Gemini" },
  { id: "OPENAI", name: "OpenAI" },
];

function ModeCard({ mode, current, onSelect, icon, title, description, disabled = false }: {
  mode: AiMode;
  current: AiMode;
  onSelect: (mode: AiMode) => void;
  icon: ReactNode;
  title: string;
  description: string;
  disabled?: boolean;
}) {
  const selected = mode === current;
  return (
    <label
      className={`flex cursor-pointer flex-col gap-1 rounded-xl border p-3 text-sm transition ${
        selected ? "border-accent-purple/60 bg-accent-purple/10" : "border-white/10 hover:bg-white/5"
      } ${disabled ? "cursor-not-allowed opacity-50" : ""}`}
    >
      <span className="flex items-center gap-2 font-medium text-white">
        <input type="radio" name="ai-mode" checked={selected} disabled={disabled} onChange={() => onSelect(mode)} />
        {icon}
        {title}
      </span>
      <span className="text-xs text-slate-400">{description}</span>
    </label>
  );
}

function Field({ label, htmlFor, hint, children }: { label: string; htmlFor: string; hint?: ReactNode; children: ReactNode }) {
  return (
    <div>
      <label htmlFor={htmlFor} className="mb-1 block text-xs font-medium uppercase tracking-wide text-slate-400">{label}</label>
      {children}
      {hint && <p className="mt-1 text-xs text-slate-500">{hint}</p>}
    </div>
  );
}

function ModelField({ value, onChange, models, loading, error, onLoad, canLoad }: {
  value: string;
  onChange: (value: string) => void;
  models: string[];
  loading: boolean;
  error?: string;
  onLoad: () => void;
  canLoad: boolean;
}) {
  return (
    <Field label="Model" htmlFor="ai-model" hint={error ?? "Model ids change over time; load the current list from your provider."}>
      <div className="flex gap-2">
        <input
          id="ai-model"
          list="ai-model-options"
          value={value}
          onChange={(e) => onChange(e.target.value)}
          placeholder="e.g. a current Groq or Gemini model id"
          className="input flex-1"
        />
        <datalist id="ai-model-options">
          {models.map((m) => <option key={m} value={m} />)}
        </datalist>
        <button type="button" className="btn-secondary" onClick={onLoad} disabled={!canLoad || loading}>
          {loading && <Loader2 className="h-3.5 w-3.5 animate-spin" aria-hidden="true" />}
          Load models
        </button>
      </div>
    </Field>
  );
}
