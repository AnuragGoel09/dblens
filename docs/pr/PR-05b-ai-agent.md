# PR 5b — Ask the plan, AI second opinion, evaluation scorecard

Branch: `feature/pr5b-ai-agent` (based on `feature/pr5-ai-explanations`)

## Summary

Builds on PR 5's grounded explanations with three AI features that stay checked against the plan:
a tool-calling agent that answers questions by looking things up in the plan, an AI review of DBLens's own
findings and index recommendations with a column check on any index it proposes, and a scorecard that
measures the AI on the real fixtures. Also updates the home page. Core analysis still needs no AI. Design:
[docs/AI.md](../AI.md).

## What's included

- **Tool calling in the provider layer**: `ToolSpec`, `ToolCall`, tool and assistant-with-calls messages,
  `tools`/`tool_choice`, optional `reasoning_effort` (dropped on retry if rejected), `Retry-After` carried on
  rate-limit errors, the provider's error code (e.g. `tool_use_failed`, never its message) in errors, HTTP 413 (request too large for the per-minute limit) mapped to a rate limit, and a clear
  message when a model rejects tools.
- **Ask the plan** (`PlanAgent`, `PlanTools`, `AgentRequest`, `AgentAnswer`): compact overview plus five
  read-only tools over the anonymized analysis (`get_node`, `find_nodes`, `top_nodes`, `get_finding`,
  `get_index_recommendations`). At most 4 model calls per question, the last without tools; numbers verified
  against the full plan context plus every lookup; unknown operation ids reported; history from the browser
  filtered to user and assistant turns and re-anonymized; waits out a short `Retry-After` once; falls back to
  the full context for models without tool calling. Answers list the lookups made, hypotheses and follow-ups.
- **Second opinion** (`ReviewService`, `Review`, `ColumnCatalog`): agree/disagree/unsure with priority per
  finding, keep/change/skip per index recommendation, up to three possibly missed problems. Proposed indexes
  are checked column by column against the columns the plan shows on that table; SQL is written by DBLens only
  when every column is confirmed. Prepare/complete endpoints for browser-side Ollama.
- **Leak check** (`LeakCheck`) and **scorecard** (`dev.dblens.eval.Scorecard`, `scripts/scorecard.sh`):
  valid-JSON rate, answers with every number in the plan, unknown ids, leaks, latency and model calls per
  feature, as Markdown. `--dry-run` needs no key. The Spring Boot main class is now pinned in the POM because
  the jar contains a second `main`.
- **API**: `POST /plans/ask`, `POST /plans/review`, `/plans/review/prepare`, `/plans/review/complete`. The demo
  quota logic is shared by all AI endpoints (one unit per explanation, question or review; not charged for
  provider outages; model fallback).
- **Frontend**: the AI section is now tabbed (Explain, Ask the plan, Second opinion) on the analyzer and Plan
  Details. Chat with starter questions, follow-up chips, "looked at" lists, cited operations and warnings for
  numbers not in the plan; review with verdict badges, priority order, "no opinion" for skipped findings and a
  column-by-column check for proposed indexes.
- **Home page**: an "AI that shows its work" section (the three tools and their safeguards), a fourth "Ask the
  AI (optional)" step, a "Private by design" card, and comparison marked as coming soon, since it ships in PR 6.

## Tests

- Backend domain tests (run without Spring): 184 pass, 41 of them new: `PlanToolsTest` (8), `PlanAgentTest`
  (13), `ReviewServiceTest` (8), `ColumnCatalogTest` (4), `LeakCheckTest` (2), and 6 new tool-calling tests in
  `OpenAiCompatibleProviderTest` (against a real local HTTP server).
- `AiControllerTest`: 4 new tests (ask with a lookup, one quota unit and a dropped "system" turn; blank
  question; review with checked SQL; review browser flow).
- Frontend: `AskPlanPanel.test.tsx` (3), `ReviewPanel.test.tsx` (3), 4 new cases in `ai.test.ts`, home page
  assertions in `App.test.tsx`.
- Scorecard `--dry-run` over all 18 fixtures: 54 runs, 0 leaks.

## How to try it

1. `docker compose up --build -d`, open http://localhost:8088, **Load sample plan** → **Analyze**.
2. In **AI analysis**, open **Ask the plan** and click "Why is this query slow?". Expand "Looked at…" to see
   the lookups.
3. Open **Second opinion** → **Get a second opinion**.
4. `scripts/scorecard.sh --limit 6` to score the demo model; the report lands in `docs/eval/scorecard.md`.

## Commit message

```
feat: ask-the-plan agent, AI second opinion and evaluation scorecard (PR 5b)

- Tool calling in the OpenAI-compatible provider (tools, tool messages,
  reasoning effort, Retry-After, 413 handling)
- "Ask the plan": agent with five read-only, anonymized plan lookups,
  bounded steps, verified numbers and ids, stateless history
- Second opinion on findings and index recommendations; proposed
  indexes checked column by column against the plan
- Leak check over every fixture and feature; evaluation scorecard
  (valid JSON, numbers not in plan, leaks, latency) with a Docker script
- Tabbed AI section on the analyzer and Plan Details; home page
  "AI that shows its work" section
```
