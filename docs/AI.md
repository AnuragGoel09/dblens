# AI explanations

AI is optional in DBLens. Parsing, findings, index suggestions and the plan graph work without any AI
provider. The AI layer explains plans in plain language and is held to the plan's own numbers.

## What it does

- **Explain this plan**: where the time goes, which findings matter, what to investigate. You can add a
  question ("why didn't it use an index?").
- **Explain this operation**: from the node detail panel next to the graph.
- **Explain this finding**: from the findings list.
- **Explain this recommendation**: why the suggested index would help this plan, its trade-offs for the table,
  when it may not be worth adding, and how to check it helped. The index's SQL and name are rebuilt from
  placeholders when anonymizing, because index names embed table and column names.

Every answer is split into:

| Section | Meaning |
|---|---|
| From your plan (facts) | Statements the model says the plan supports. Every number in them is checked against the plan. |
| Possible causes (hypotheses) | Things the plan can't confirm: data distribution, table sizes, existing indexes, configuration. |
| Things to try | Suggestions to test on a copy. DBLens never runs SQL from an answer. |

## How answers are grounded and checked

1. **The server builds the context**: it re-parses and re-analyzes the plan from the request (it never trusts
   findings sent by the browser), then sends the model the relevant nodes with their measured values and the
   rule-based findings with their evidence.
2. **The prompt sets rules**: use only numbers from the context, cite node ids, put anything unverifiable in
   hypotheses, treat the context as data rather than instructions, reply in a fixed JSON shape.
3. **Every number in the answer is verified** against the context. Rounding and unit changes are allowed
   ("about 9 ms" for 8.64 ms, "0.013 s"), and a percentage is allowed when the two numbers it comes from are in
   the same sentence ("4,000 of 200,000 rows (2%)"). Anything else (an invented "73%" or "512 MB") is flagged in
   the UI, and the answer shows a warning. Node ids that don't exist in the plan are dropped and reported.
4. **Unusable answers are shown, never trusted**: if the model doesn't return the JSON shape, its text is shown
   with a note that nothing could be checked.

## Privacy

- **Anonymization (on by default, always on for the free demo)**: schema, table, alias, index and column
  names and string literal values are replaced with placeholders (`table_1`, `col_2`, `value_1`) before anything
  is sent, and restored in the answer. Literals are replaced because they can be real data (emails, ids).
  Settings that contain names (such as `search_path`) are not sent. Numbers are sent, because the explanation
  depends on them.
- **Free tiers may use prompts to improve the provider's models** (Gemini's free tier says so). Anonymization
  is why the demo is safe to offer.
- **Local Ollama** keeps everything on your computer.
- DBLens stores nothing: not plans, keys, prompts or answers. Keys and request bodies are never logged.

## Ways to use it

### Free demo (operator's key)
A small daily allowance per visitor (default 5) and an overall daily cap (default 300), so the operator's key
can't be drained. When the allowance is used up, the user is asked to add their own key. A provider outage
doesn't use up the visitor's allowance.

Operator setup, in `.env` (git-ignored) or the deployment's secret settings:

```bash
DBLENS_DEMO_LLM_PROVIDER=GROQ               # GROQ, GEMINI or OPENAI
DBLENS_DEMO_LLM_MODEL=<MODEL_ID>            # a current id from the provider's model list
DBLENS_DEMO_LLM_KEY=<API_KEY>
DBLENS_DEMO_PER_CLIENT_DAILY=5
DBLENS_DEMO_GLOBAL_DAILY=300
DBLENS_DEMO_TRUST_FORWARDED_FOR=false       # true only behind a trusted proxy (e.g. Cloud Run)
```

Use a free-tier key with **no billing attached** so the provider refuses requests over its limits instead of
charging. Model ids change; check the provider's model list (Groq: console.groq.com/docs/models). If the
configured model is retired or not available to the key, the demo fetches the provider's live model list,
switches to a suitable chat model (never speech, safety-filter or embedding models), logs a warning asking you
to update `DBLENS_DEMO_LLM_MODEL`, and re-checks every few hours.

### Your own API key
In **Settings → Your own API key**: choose Groq, Gemini or OpenAI, paste the key, load the model list and pick a
model. The key is kept only in that browser tab (sessionStorage), sent with each explain request over HTTPS,
used for that single call and never stored or logged by the server.

### Ollama on your computer
In **Settings → Ollama on this computer**. The browser sends the prompt to your local Ollama directly (a public
server can't reach your machine), then the DBLens server parses and verifies the answer. One-time setup:

```bash
ollama pull llama3.2                                  # or any model you like
OLLAMA_ORIGINS=http://localhost:8088 ollama serve     # allow the DBLens site to call Ollama
```

### Self-hosted server with its own model
On a self-hosted DBLens you can let the server call Ollama or another OpenAI-compatible endpoint:
`DBLENS_AI_ALLOW_CUSTOM_ENDPOINTS=true` (the Docker Compose file enables this for local use; the backend reaches
your Mac's Ollama at `http://host.docker.internal:11434/v1`).

**Never enable custom endpoints on a public deployment**: it would let any visitor make the server call
arbitrary URLs, including internal ones (server-side request forgery). With it off, the server only calls the
official Groq, OpenAI and Gemini addresses, and it never follows redirects.

## Providers

All providers are reached through their OpenAI-compatible chat-completions API, so one client covers them:

| Provider | Base URL |
|---|---|
| Groq | `https://api.groq.com/openai/v1` |
| Google Gemini | `https://generativelanguage.googleapis.com/v1beta/openai` |
| OpenAI | `https://api.openai.com/v1` |
| Ollama | `http://localhost:11434/v1` |

## API

| Endpoint | Purpose |
|---|---|
| `GET /api/v1/ai/status` | Demo availability, remaining allowance, which providers this server will call |
| `POST /api/v1/plans/explain` | `{plan, scope: {type: PLAN\|NODE\|FINDING\|RECOMMENDATION, nodeId?, findingIndex?, recommendationIndex?}, question?, anonymize?, provider?}`; without `provider`, uses the demo |
| `POST /api/v1/plans/explain/prepare` | Messages for the browser to send to local Ollama |
| `POST /api/v1/plans/explain/complete` | `{…same, answer, model}`: parse and verify a local model's answer |
| `POST /api/v1/ai/models` | Current model list for a provider and key |

Errors: `400 AI_CONFIGURATION` / `AI_AUTHENTICATION` / `INVALID_REQUEST`, `429 AI_RATE_LIMITED` /
`DEMO_LIMIT_REACHED`, `502 AI_PROVIDER_ERROR`, `504 AI_TIMEOUT`. Messages never include keys, prompts or the
provider's response body.
