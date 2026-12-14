# PR 5 — Optional, grounded AI explanations

Branch: `feature/pr5-ai-explanations` (based on `feature/pr4-visualization`)

## Summary

Adds plain-language AI explanations of a plan, an operation or a finding, grounded in the deterministic
analysis and checked against the plan's numbers. Works with a free demo on the operator's key, the user's own
key (Groq, Gemini, OpenAI), or Ollama on the user's computer. Core analysis still needs no AI. Full design:
[docs/AI.md](../AI.md).

## What's included

- **Provider layer** (`explain.llm`): one OpenAI-compatible client on the JDK HTTP client (no SDK dependency)
  for Groq, Gemini, OpenAI and Ollama; JSON-mode with automatic fallback; user-safe error mapping; endpoint
  policy against server-side request forgery (official cloud URLs only unless self-hosting allows custom
  endpoints; redirects never followed).
- **Explanation engine** (`explain`): scoped context builder (plan / node and its neighbours / finding),
  anonymizer (names and literals → placeholders, restored in answers), fixed system prompt with grounding
  rules, tolerant JSON parser, **number verifier** that flags any number not found in the plan, node-id
  validation, and a prepare/finish split for browser-side Ollama.
- **API**: `/plans/explain`, `/plans/explain/prepare`, `/plans/explain/complete`, `/ai/status`, `/ai/models`;
  stateless (plans are re-parsed and re-analyzed, never trusted from the client); demo quota per visitor and per
  day, not charged on provider outages.
- **Frontend**: Settings page (free demo, own key kept in the tab's sessionStorage only, Ollama setup, model list,
  anonymize toggle, privacy notes); "Explain with AI" for the plan (with optional question), each operation and
  each finding; explanation panel separating facts, hypotheses and things to try, with verification badges and
  warnings.
- **History** keeps the pasted plan so explanations work from Plan Details too.
- **Demo model fallback**: if the configured model is retired or unavailable to the key, the demo switches to a
  suitable chat model from the provider's live list (found during first real use: a 404 for a listed model).
- **Fixes from the first real run** (gpt-oss-120b): space-separated thousands ("200 000") are understood, and
  capitalised placeholders ("Table_1") are restored.
- **Config**: `dblens.ai.*` via environment variables; Docker Compose passes the demo settings from `.env`.

## Decisions

- **Verification over instructions.** The prompt tells the model not to invent numbers; the verifier checks it.
  Two bugs found by its own tests during development shaped the final rules: derived percentages are accepted
  only when both operands appear in the same sentence (any-two-numbers matching accepted invented values by
  coincidence), and each unit interpretation has its own rounding tolerance.
- **Anonymize by default, always for the demo**, because free tiers may train on prompts. Literal values are
  replaced too. Conditions are parsed so columns are found, but DBLens-written prose is only matched against
  known names, so English words are never mistaken for columns.
- **Stateless and re-analyzed server-side**: the server never trusts findings or evidence sent by the client.
- **No hard-coded model ids**: providers retire models often; the model comes from config or the live list.
- **Browser-side Ollama** rather than server-side for public deployments: the server can't reach a user's
  machine, and the prepare/complete split keeps verification on the server.
- **ArchUnit**: `explain` has no Spring dependency, and the deterministic packages (`plan`, `analysis`,
  `recommendation`) may not depend on `explain`, so core analysis can never require AI.

## Not in PR 5

| Item | Where |
|---|---|
| Evaluation scorecard: fixed questions over the fixtures, measuring unverified numbers, missed findings, latency and cost per model, published in the README | PR 5b |
| "Ask the plan" agent with tool calling (`get_node`, `get_findings`…) for large plans and follow-up chat | PR 5b |
| Streaming answers | Later |
| AI-written query rewrites as SQL diffs | Later |
| AI comparison of two plans | With PR 6 |
| Persisting the demo quota across restarts / multiple instances | When deployed with more than one instance |

## Tests

| Test | Covers |
|---|---|
| `OpenAiCompatibleProviderTest` (10) | Against a real local HTTP server: request shape, bearer key, JSON-mode fallback, 401/404/429/5xx, empty and malformed answers, timeout, unreachable host, missing model, model list, no key → no header; key and provider body never in messages |
| `EndpointPolicyTest` (4) | Official URLs, SSRF refusals (metadata IP, Ollama, custom) on public servers, self-hosted allowances, malformed URLs and embedded credentials |
| `AnonymizerTest` (9) | Tables, aliases, columns, literals, casts and multi-word types, quoted identifiers, prose safety, restore, schemas and indexes, disabled mode |
| `NumberVerifierTest` (7) | Rounding, units, derived ratios with operands, invented metrics, small counts and identifiers ignored |
| `ExplanationParserTest` (4) | Shape, code fences, caps, unusable answers |
| `ExplanationServiceTest` (11) | No real names in prompts (all fixtures), opt-out, restore + verify + unknown node ids, unstructured answers, node and finding scopes, invalid scopes, prepare/finish equals explain |
| `ModelChooserTest` (3) | Configured model kept, preferred fallback, never speech/safety/system models |
| `AiControllerTest` (12) | Status without the key, demo flow, per-visitor limit, no charge on outages, own provider, error mapping, invalid scope, browser flow, model list |
| `ArchitectureTest` (+1 rule) | Deterministic analysis can't depend on AI |
| Frontend: `aiSettings.test.ts`, `ai.test.ts`, `ExplanationPanel.test.tsx`, `SettingsPage.test.tsx` | Session-only key, settings validation, demo/own/Ollama request flows, verification display, settings UI |

All domain tests were run during development (plan, analysis, recommendation and explanation packages), along with
the pure frontend tests. The Spring, ArchUnit and React tests need the full dependency set and run locally / in CI.

## How to verify

```bash
cd backend && mvn verify
cd ../frontend && npm install && npm run build && npm test
cd .. && docker compose up --build -d
# With DBLENS_DEMO_LLM_* in .env: Query Analyzer → Load sample plan → Analyze → "Explain this plan with AI"
```

## Suggested commit message

```
feat: optional grounded AI explanations (PR 5)

- OpenAI-compatible provider layer for Groq, Gemini, OpenAI and Ollama
  with SSRF-safe endpoint policy and user-safe errors
- Explanation engine: scoped context from the deterministic analysis,
  anonymization of names and literals, grounding prompt, tolerant parser
- Number verifier flags any number in the answer that isn't in the plan;
  unknown node ids dropped and reported
- Free demo with per-visitor and daily caps, own-key mode (key kept in the
  browser tab only), and browser-side local Ollama
- Explain actions for plan, operation, finding and index recommendation;
  settings page; docs
- Demo falls back to an available model if the configured one is retired
```
