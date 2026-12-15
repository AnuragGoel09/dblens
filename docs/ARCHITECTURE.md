# DBLens — Architecture

Status: PR 1 (foundation), PR 2 (plan parser), PR 3 (deterministic analyzer and index recommendations),
PR 4 (interactive visualization) and PR 5 (optional AI explanations) implemented. Later PRs are marked with their milestone.

## 1. Proposed architecture

DBLens is a **modular monolith**: one Spring Boot service, one React single-page app and one PostgreSQL
database, started together with Docker Compose.

```
 Browser (React SPA)                      Spring Boot backend (Java 21)                 PostgreSQL
 ┌────────────────────────┐   /api/v1   ┌──────────────────────────────────────┐   ┌──────────────────┐
 │ Landing, Analyzer,     │────────────▶│ api  (controllers, DTOs, errors)     │   │ shared_reports   │
 │ Details, Compare,      │   JSON      │  │                                   │   │ (opt-in only)    │
 │ History (localStorage),│◀────────────│  ▼                                   │   └──────────────────┘
 │ Settings (BYOK keys in │             │ plan.parser → plan.model → analysis  │            ▲
 │ sessionStorage)        │             │   → recommendation → comparison      │            │
 └────────────────────────┘             │ explain (LLM providers, optional) ───┼──▶ OpenAI-compatible
                                        │ report  (export + opt-in sharing) ───┼────────────┘  / Gemini / Ollama
                                        └──────────────────────────────────────┘
```

### Key decisions and why

| Decision | Why |
|---|---|
| Single Maven module, modules as Java packages | The spec asks for a modular monolith without over-engineering. Packages with one public entry point each give the same separation as Maven multi-module with far less build ceremony. If a module later needs independent release (for example the parser for the CLI in PR 8), it can be extracted then. |
| Domain packages (`plan.*`, `analysis`, `recommendation`, `comparison`) are plain Java with **no Spring imports** | The parser and analyzer must be testable without starting Spring Boot. Enforced by `ArchitectureTest`, along with the direction plan ← analysis ← recommendation. |
| **Analysis is stateless by default** — nothing about a submitted plan is stored on the server | Execution plans expose table, column and index names. The spec requires explicit consent before a report is uploaded. So `POST /plans/analyze` returns the full result and keeps nothing; analysis history lives in the browser (localStorage). The database is used only for reports a user explicitly chooses to share. |
| BYOK LLM keys are kept in the browser (sessionStorage) and sent per request; the server never persists them | Satisfies "do not store API keys in plaintext" without building key encryption and rotation. Keys are redacted from logs. A server-side Ollama URL can be configured by the operator through an environment variable. |
| Errors use RFC 9457 Problem Details (`application/problem+json`) | Spring 6 supports this natively; it gives clients a stable, documented error shape and never includes stack traces. |
| Spring JDBC rather than JPA for now | The only table planned is a JSONB blob with an expiry date. JPA adds mapping and lazy-loading complexity with no benefit here. JPA can be introduced if a real relational model appears. |
| No Redis | No demonstrated need. Rate limiting (if public hosting needs it) can start in-process. |
| Tailwind v4 + React Router + TanStack Query in the frontend | Per spec. React Flow arrived with the graph (PR 4); Monaco and Recharts arrive with the PRs that need them. |
| Graph layout and model are plain TypeScript, React Flow only renders | Unit-testable without a browser; a simple tidy-tree layout fits plans (always trees) without dagre/elk. |

### Backend modules (Java packages under `dev.dblens`)

| Package | Responsibility | Spring? | PR |
|---|---|---|---|
| `api` | REST controllers, request/response DTOs, validation, Problem Details error handling | yes | 1 |
| `config` | Request-size filter, JSON nesting limits, CORS | yes | 1 |
| `health` | Health check incl. database reachability | yes | 1 |
| `plan.parser` | Parse PostgreSQL `EXPLAIN (FORMAT JSON)` output (also psql aligned output) into the plan model; reject bad input with a reason and JSON path | **no** | 2 ✅ |
| `plan.model` | Immutable plan model. Every metric is a value or `null` (absent); estimates, actuals and buffers are separate records. `PlanMetrics` gives root-based totals | **no** | 2 ✅ |
| `analysis` | Rule-based findings (severity, confidence, evidence, suggested investigation, limitations) and per-node self time | **no** | 3 ✅ |
| `recommendation` | Conservative index recommendations from simple AND conditions; SQL is text only, never executed | **no** | 3 ✅ |
| `comparison` | Before/after metric changes with noise thresholds, operation matching (top-down alignment by kind, then same-table scans), changed/added/removed operations, findings resolved/introduced/persisting, warnings, verdict | **no** | 6 ✅ |
| `explain` | OpenAI-compatible provider layer with tool calling (Groq, Gemini, OpenAI, Ollama), anonymizer, grounded context and prompt, number verifier; "ask the plan" agent with read-only plan tools; second-opinion review with a column check; leak check. See docs/AI.md | **no** (JDK HTTP client) | 5 ✅, 5b ✅ |
| `eval` | AI evaluation scorecard over the real fixtures (command-line tool in the same jar) | **no** | 5b ✅ |
| `report` | Markdown reports for analyses and comparisons (optionally anonymized); opt-in shared reports and retention later | no (export); yes (sharing) | 7 (export ✅) |

**Deployment (PR 7):** free on Render (`render.yaml`): static frontend plus a Docker backend in profile
`nodb` (no database, since nothing is stored), kept awake by a scheduled ping. See docs/DEPLOY.md.

### Plan model (implemented in PR 2)

```java
record PlanNode(String id, int depth, String nodeType,
                String relationName, String schema, String alias, String indexName,
                String joinType, String strategy, String parentRelationship, String subplanName,
                Boolean parallelAware,
                Estimates estimates,            // startupCost, totalCost, planRows, planWidth (null with COSTS OFF)
                Actuals actuals,                // per-loop times, rows, loops; null without ANALYZE
                Buffers buffers,                // shared/local/temp blocks; null without BUFFERS
                Map<String, Object> details,    // every other key verbatim, in input order
                List<PlanNode> children) {}

record ParsedPlan(PlanNode root, Double planningTimeMs, Double executionTimeMs, Buffers planningBuffers,
                  Map<String, String> settings, List<Map<String, Object>> triggers,
                  Capabilities capabilities) {}   // costs, actuals, timing, buffers present?
```

`null` means "not in the input". The UI renders absent values as "not available", never as 0. Rows and times
stay per loop as PostgreSQL reports them; totals across loops are computed explicitly. Plan-wide totals come
from the root node, because PostgreSQL's parent counts already include their children.

## 2. Repository structure

```
dblens/
├── backend/                       Spring Boot service (Maven)
│   ├── src/main/java/dev/dblens/
│   │   ├── DbLensApplication.java
│   │   ├── api/                   controllers, DTOs, GlobalExceptionHandler
│   │   ├── config/                RequestSizeLimitFilter, JacksonConfig, WebConfig
│   │   └── health/                HealthService
│   ├── src/main/resources/
│   │   ├── application.yml
│   │   └── db/migration/          Flyway migrations
│   ├── src/test/java/…            unit tests (*Test) and Testcontainers tests (*IT)
│   ├── Dockerfile
│   └── pom.xml
├── frontend/                      React + TypeScript + Vite + Tailwind
│   ├── src/
│   │   ├── api/                   typed API client + TanStack Query hooks
│   │   ├── components/            layout, sidebar, cards, status badge
│   │   ├── pages/                 one file per page
│   │   └── test/                  test setup
│   ├── Dockerfile, nginx.conf
│   └── package.json
├── fixtures/                      real PostgreSQL 16 EXPLAIN JSON + generator script (PR 2)
├── docs/
│   ├── ARCHITECTURE.md            this file
│   └── pr/PR-01-foundation.md     PR description, decisions, verification
├── .github/workflows/ci.yml
├── docker-compose.yml
├── .env.example
├── LICENSE                        MIT
└── README.md
```

## 3. Database schema

Persistence is needed only for **opt-in shared reports** (PR 7). Everything else is stateless.

```sql
-- V1__baseline.sql (PR 1): proves migrations run; no product data.
CREATE TABLE app_info (key TEXT PRIMARY KEY, value TEXT NOT NULL);

-- V2__shared_reports.sql (planned, PR 7)
CREATE TABLE shared_reports (
    id                UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    created_at        TIMESTAMPTZ NOT NULL DEFAULT now(),
    expires_at        TIMESTAMPTZ NOT NULL,          -- retention is configurable (dblens.reports.retention)
    delete_token_hash TEXT        NOT NULL,          -- SHA-256 of a random token returned once to the creator
    format_version    INT         NOT NULL,
    title             TEXT,
    payload           JSONB       NOT NULL,          -- the exported report the user consented to share
    size_bytes        INT         NOT NULL CHECK (size_bytes <= 2097152)
);
CREATE INDEX idx_shared_reports_expires_at ON shared_reports (expires_at);
```

No user accounts, no API keys and no analysis history are stored on the server.

## 4. API contract

Base path `/api/v1`. JSON in and out. Request bodies are limited to 2 MiB, JSON nesting to 1,000 levels and plans to
20,000 nodes by default (configurable). Errors are Problem Details:

```json
{
  "type": "https://dblens.dev/errors/payload-too-large",
  "title": "Payload too large",
  "status": 413,
  "detail": "Request body exceeds the 2097152-byte limit.",
  "code": "PAYLOAD_TOO_LARGE",
  "errors": []
}
```

| Method & path | Purpose | Success | Errors | PR |
|---|---|---|---|---|
| `GET /health` | Service and database status | 200 `{status:"UP", version, database:{status:"UP"}}`; 503 if the database is down | — | 1 |
| `POST /plans/analyze` | Parse and analyze one plan. `plan` is the JSON or the raw pasted text. Optional `query` text is never executed | 200 `AnalysisResponse` | 400 `VALIDATION_ERROR`/`MALFORMED_JSON`, 413 `PAYLOAD_TOO_LARGE`, 422 `UNPARSEABLE_PLAN` with `reason` (EMPTY_INPUT, MALFORMED_JSON, NOT_A_PLAN, MULTIPLE_PLANS, INVALID_FIELD, TOO_LARGE) and `path` | 2–3 ✅ |
| `POST /plans/compare` | Analyze and compare `before` and `after` plans of the same query | 200 `{before: AnalysisResponse, after: AnalysisResponse, comparison: {verdict, verdictBasis, headline, metrics[], nodeChanges[], matches[], findings, warnings[]}}` | 400 `VALIDATION_ERROR`; 422 `UNPARSEABLE_PLAN` naming the side | 6 ✅ |
| `GET /ping` | Keep-alive for pingers: no body, no work | 204 | — | 7 ✅ |
| `POST /plans/report` | Markdown report of an analysis `{plan, title?, anonymize?}` | 200 `text/markdown` | as `/plans/analyze` | 7 ✅ |
| `POST /plans/compare/report` | Markdown report of a comparison `{before, after, title?, anonymize?}` | 200 `text/markdown` | as `/plans/compare` | 7 ✅ |
| `POST /plans/compare/explain` (+ `/prepare`, `/complete`) | AI summary of the change, grounded in the comparison; ids `b…`/`a…` | 200 explanation | as `/plans/explain` | 6 ✅ |
| `POST /plans/explain` (+ `/prepare`, `/complete`) | AI explanation of a plan, node or finding; the server re-analyzes the plan sent | 200 `{summary, facts[], hypotheses[], nextSteps[], verification, provider, model}` | 400 `AI_CONFIGURATION`/`AI_AUTHENTICATION`/`INVALID_REQUEST`, 429 `AI_RATE_LIMITED`/`DEMO_LIMIT_REACHED`, 502 `AI_PROVIDER_ERROR`, 504 `AI_TIMEOUT` | 5 ✅ |
| `GET /ai/status`, `POST /ai/models` | Demo availability and allowance; a provider's current models | 200 | 400 | 5 ✅ |
| `POST /plans/ask` | "Ask the plan": a question answered by a model that looks things up in the plan; the browser sends earlier turns | 200 `{answer, answerVerified, nodeIds[], hypotheses[], followUps[], lookups[], verification, provider, model}` | as `/plans/explain` | 5b ✅ |
| `POST /plans/review` (+ `/prepare`, `/complete`) | AI second opinion on the findings and index recommendations, with proposed indexes checked against the plan's columns | 200 `{summary, findings[], indexes[], missed[], verification, provider, model}` | as `/plans/explain` | 5b ✅ |
| `POST /reports` | Share a report; body must contain `"consent": true` | 201 `{id, url, deleteToken, expiresAt}` | 400, 413 | 7 |
| `GET /reports/{id}` | Fetch a shared report | 200 report | 404 | 7 |
| `DELETE /reports/{id}` | Delete with `X-Delete-Token` header | 204 | 403, 404 | 7 |

`AnalysisResponse`:

```json
{
  "analysisId": "uuid (client-side identifier, not stored on the server)",
  "summary":   { "nodeCount": 4, "maxDepth": 2, "rootNodeType": "Hash Join",
                 "capabilities": { "costs": true, "actuals": true, "timing": true, "buffers": true },
                 "settings": {}, "unavailableMetrics": [] },
  "metrics":   { "planningTimeMs": 0.6, "executionTimeMs": 13.2, "totalCost": 4834.68,
                 "estimatedRows": 4067, "actualRows": 4000, "sharedHitBlocks": 1874, "sharedReadBlocks": 0 },
  "plan":      { "id": "n0", "nodeType": "Hash Join", "estimates": {}, "actuals": {}, "buffers": {},
                 "details": { "Hash Cond": "..." }, "children": [] },
  "nodeStats": { "n1": { "inclusiveTimeMs": 8.98, "selfTimeMs": 8.98, "selfTimeShare": 0.68, "timingPrecise": true } },
  "findings":  [ { "ruleId": "seq-scan-filter-discards-rows", "severity": "WARNING", "confidence": "MEDIUM",
                   "title": "...", "explanation": "...", "nodeIds": ["n1"],
                   "evidence": [ { "nodeId": "n1", "label": "Rows removed by filter", "value": 196000 } ],
                   "suggestedInvestigation": "...", "limitations": "..." } ],
  "recommendations": [ { "id": "rec-1", "relation": "orders", "columns": ["status"],
                         "sql": "CREATE INDEX CONCURRENTLY idx_orders_status ON orders (status);",
                         "rationale": "...", "tradeOffs": "...", "caveats": ["..."], "confidence": "MEDIUM",
                         "basedOn": ["seq-scan-filter-discards-rows"], "nodeIds": ["n1"] } ]
}
```

A metric missing from the input is omitted or `null` and listed in `summary.unavailableMetrics`; it is never
filled in with 0.

**Departures from the suggested endpoints, and why:** the spec suggests `POST /plans/{id}/explain` and
`GET /plans/{id}`. Both require the server to keep submitted plans, which conflicts with the privacy
requirement that nothing is uploaded or kept without consent. DBLens therefore makes explain stateless
(`POST /plans/explain`, the client sends the analysis back) and puts stored items under `/reports`, which only
exist after explicit consent.

## 5. UI page structure

Routes (React Router):

| Route | Page | Contents |
|---|---|---|
| `/` | Landing | Hero, product preview, features, "AI that shows its work" section, how it works, example input, GitHub and docs CTAs. States: free and open source, no sign-up, no database connection, works with pasted EXPLAIN JSON |
| `/app/analyze` | Dashboard / Query Analyzer | Plan input, Analyze button, cards for execution time, total cost and rows, plan structure list, interactive graph with node details (PR 4), findings, recommendations (PR 3), AI section with Explain, Ask the plan and Second opinion tabs (PR 5, 5b) |
| `/app/plans/:analysisId` | Execution Plan Details | Full-height graph and node inspector, findings and recommendations, loaded from browser history (PR 4) |
| `/app/compare` | Plan Comparison | Two inputs (paste, pick from history, or one of three real example pairs), verdict, warnings, metrics table, what changed in the plan, findings resolved/new/still present, both graphs side by side with linked selection, AI summary of the change (PR 6) |
| `/app/history` | Analysis History | Last 20 analyses stored in this browser only (localStorage), named by the user or automatically (top operation, tables, time), with open, rename, delete and clear all (PR 4, naming PR 6) |
| `/app/settings` | Settings | AI mode (free demo, own key kept in the tab only, local Ollama), provider, model list, anonymize toggle (PR 5) |
| `/docs` | About / Documentation | Input format, how to capture EXPLAIN JSON, limitations, security model |

App pages share a layout with the sidebar: Home, Query Analyzer, Plan History, Compare Plans, Settings, About.

Visual direction: dark navy background, purple-to-blue accent gradient, rounded cards with subtle borders,
minimal animation. (The spec refers to a visual reference image; it was not included with the spec, so PR 1
follows the written direction. The theme lives in `frontend/src/index.css` so it can be adjusted when the
image is available.)

## 6. Deferred and out of scope

AI explanations (PR 5), the "ask the plan" agent, the second opinion and the evaluation scorecard (PR 5b) are
optional and grounded in the deterministic findings; see docs/AI.md. The AI summary of a comparison arrived with PR 6.
Still deferred: an MCP server, CLI and GitHub Action (PR 8). Comparison charts (Recharts) were left out: a
metrics table with directions says the same with less weight. The full list
of what PR 3 deliberately leaves out, AI-related and otherwise, is in `docs/pr/PR-03-analyzer.md`.

## 7. Things deliberately smaller than the full spec

| Spec item | MVP approach | Reason |
|---|---|---|
| Text-format `EXPLAIN` input | JSON only first; text format documented as unsupported with a clear error | Text output is ambiguous to parse reliably; JSON is the spec's stated primary format |
| Index recommendations from column metadata | Plan-only evidence: filters and nested-loop join keys, simple AND conditions only | No database connection in the MVP, so table statistics and existing indexes aren't visible |
| Rate limiting | In-process limiter, only if public hosting needs it | No demonstrated need yet |
| MCP server / CLI | PR 8, after the core is stable | Per spec |
