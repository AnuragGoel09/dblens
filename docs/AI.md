# AI features

AI is optional in DBLens. Parsing, findings, index suggestions and the plan graph work without any AI
provider. The AI layer explains plans in plain language, answers questions about them and reviews DBLens's own
findings, and it is held to the plan's own numbers throughout.

The three tools sit in the **AI analysis** section of the analyzer and of Plan Details: **Explain**, **Ask the
plan** and **Second opinion**. Each free-demo request (an explanation, one question, or one review) uses one
unit of the visitor's daily allowance.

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

## Ask the plan

A chat about one plan. Instead of receiving everything up front, the model gets a compact overview (timings,
findings and recommendations by title, and the operations that cost the most; every operation for plans of up
to 25) and **looks things up** with read-only tools:

| Tool | Returns |
|---|---|
| `get_node` | One operation in full: estimated and actual rows, loops, timings, buffers, conditions, sort and hash details, parent and children, findings on it |
| `find_nodes` | Operations by node type and/or table |
| `top_nodes` | Operations ranked by self time, row misestimate, shared blocks read or cost |
| `get_finding` | One finding with explanation, evidence and limitations |
| `get_index_recommendations` | The index recommendations with SQL, rationale, trade-offs and caveats |

The tools only read DBLens's own analysis of the pasted plan, anonymized exactly like the rest of the context.
They never touch a database or run SQL. Each answer lists the lookups the model made ("Looked at operation n3"),
the operations it is about, hypotheses kept apart from the answer, and up to three follow-up questions.

- **Checked like explanations**: every number is verified against everything the model was shown (the full plan
  context plus each lookup's result), and unknown operation ids are reported.
- **Stateless**: the browser sends the last few turns back with each question; the server keeps no conversation
  and drops any turn that isn't a user question or an earlier answer, so a client can't inject instructions as
  "system" or "tool" messages. Earlier turns are anonymized again before sending.
- **Bounded**: at most 4 model calls per question (the last one must answer, without tools), at most 4 lookups
  per call, and lookup results are capped. Groq's free tier allows about 8,000 tokens a minute and counts the
  requested answer length, so steps are kept small, reasoning models are asked for low reasoning effort, and a
  short "retry after" (up to 20 seconds) is waited out once.
- **Rejected steps don't lose the answer**: if the provider rejects a step (a model without tool calling, or a
  malformed tool call, which Groq reports as `tool_use_failed`), the agent answers from what it has looked up
  so far, or from the full plan context in one call, and the answer says which.
- **Local Ollama in the browser** can't be used here, because the lookups run on the server, which can't reach
  your computer. Explain and Second opinion work with it; a self-hosted server can call Ollama itself.

## Second opinion

A model reviews DBLens's rule-based findings and index recommendations:

- each finding: **agree / disagree / unsure**, a one-sentence reason, and a priority (what to look at first);
- each index recommendation: **keep / change / skip**, with an alternative index for "change";
- up to three **possibly missed** problems, shown as guesses with the operations they concern.

DBLens checks the review before showing it. Numbers and operation ids are verified as usual, and entries for
findings or recommendations that don't exist are dropped. **A proposed index is checked column by column**
against the columns the plan actually shows for that table (read from its Filter, Index Cond, Hash Cond, Sort
Key and similar). Each column is reported as shown on the table, shown on another table, or not in the plan.
DBLens writes `CREATE INDEX CONCURRENTLY` SQL for the proposal only when every column is confirmed. The
deterministic findings remain the source of truth; the review never changes them.

## Explain the change (comparison)

On **Compare Plans**, "Explain the change with AI" summarizes why the after plan is faster or slower. The model
gets DBLens's deterministic comparison (verdict, metric changes and their assessment, changed/added/removed
operations with notes, findings resolved or introduced, warnings) and the full details of the operations that
changed, in both plans. Operation ids are prefixed so they can't be confused: `b3` is n3 in the before plan,
`a3` in the after plan. Both plans share one anonymizer, so a table has the same placeholder on both sides. The
answer is checked against everything in that context, like any explanation, and the prompt reminds the model
that each plan is a single run, so small differences may be noise.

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
- DBLens stores nothing: not plans, keys, prompts, conversations or answers. Keys and request bodies are never
  logged.
- **Tested on every fixture**: `LeakCheckTest` runs explanations, reviews, agent conversations (using every
  tool) and comparison summaries (every before/after pair, and pairs of unrelated plans) over the real PostgreSQL
  fixtures and fails if any real table, column, index, alias or literal value
  appears in what would be sent. It also proves the check catches those names when anonymization is off.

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
| `POST /api/v1/plans/ask` | `{plan, question, history?: [{role: user\|assistant, content}], anonymize?, provider?}` → `{answer, answerVerified, nodeIds, hypotheses, followUps, lookups, verification, …}` |
| `POST /api/v1/plans/review` | `{plan, anonymize?, provider?}` → `{summary, findings[], indexes[] (with checked suggestion), missed[], verification, …}` |
| `POST /api/v1/plans/review/prepare`, `/complete` | The review for browser-side local Ollama |
| `POST /api/v1/plans/compare/explain` | `{before, after, question?, anonymize?, provider?}` → explanation of the change (ids `b…`/`a…`) |
| `POST /api/v1/plans/compare/explain/prepare`, `/complete` | The same for browser-side local Ollama |
| `POST /api/v1/ai/models` | Current model list for a provider and key |

Errors: `400 AI_CONFIGURATION` / `AI_AUTHENTICATION` / `INVALID_REQUEST`, `429 AI_RATE_LIMITED` /
`DEMO_LIMIT_REACHED`, `502 AI_PROVIDER_ERROR`, `504 AI_TIMEOUT`. Messages never include keys, prompts or the
provider's response body.

## Evaluation scorecard

`dev.dblens.eval.Scorecard` runs the AI features over the real fixtures and writes a Markdown report
(`docs/eval/scorecard.md`) with, per feature: how many answers were valid JSON, how many had every number in
the plan, unknown operation ids, **leaks** (real names found in what was sent; must be zero), median latency and
model calls. It runs outside Spring, against any OpenAI-compatible provider, and paces requests for free tiers.

```bash
scripts/scorecard.sh                         # uses the provider in .env (DBLENS_DEMO_LLM_*)
scripts/scorecard.sh --limit 6 --tasks ask   # a subset
scripts/scorecard.sh --dry-run               # no key: pipeline and anonymization check only
```

Set `DBLENS_EVAL_PROVIDER`, `DBLENS_EVAL_MODEL` and `DBLENS_EVAL_API_KEY` to score a different model. A full
run over all 18 fixtures makes roughly 90 model calls, a large share of a free tier's daily tokens, so start
with `--limit`. The scorecard exits with an error if anything leaked.
