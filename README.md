# DBLens

**Understand your database before it slows down.**

DBLens is a free, open-source tool that helps backend developers understand, visualize and optimize
PostgreSQL queries using execution-plan analysis, with optional AI-powered explanations.

> **Status: early development.** Paste a PostgreSQL JSON plan and DBLens shows its full structure with real
> timings, rows, costs and buffers, evidence-backed findings, conservative index suggestions, an interactive graph,
> and optional AI explanations checked against the plan's own numbers. See the [roadmap](#roadmap).

## Principles

- **Free, no sign-up, no database connection.** Paste `EXPLAIN (FORMAT JSON)` output; that's all.
- **Never executes SQL**, neither your queries nor generated recommendations.
- **Deterministic first.** Core analysis is rule-based and works without any AI key. AI is an optional layer that
  separates facts from hypotheses, and every number it states is checked against the plan.
- **No invented numbers.** Metrics missing from your plan are shown as unavailable, never guessed.
- **Private by default.** Plans are analyzed in memory and not stored. Sharing requires explicit consent.

## Quick start

Requirements: Docker with Compose v2.

```bash
git clone https://github.com/AnuragGoel09/dblens.git
cd dblens
docker compose up --build
```

- App: <http://localhost:3000>
- API health: <http://localhost:8080/api/v1/health>

## Local development

Requirements: Java 21, Maven 3.9+, Node 22, Docker (for PostgreSQL and integration tests).

```bash
# 1. Database
docker compose up -d postgres   # or point DBLENS_DB_URL at your own PostgreSQL 16

# 2. Backend (http://localhost:8080)
cd backend
mvn spring-boot:run
mvn test          # unit tests, no Docker needed
mvn verify        # + Testcontainers integration tests (needs Docker)

# 3. Frontend (http://localhost:5173, proxies /api to the backend)
cd frontend
npm install
npm run dev
npm run lint && npm run typecheck && npm test
```

To run the backend against the Compose database, publish its port first by uncommenting `ports` under
`postgres` in `docker-compose.yml`.

### Configuration

| Variable | Default | Purpose |
|---|---|---|
| `DBLENS_DB_URL` | `jdbc:postgresql://localhost:5432/dblens` | JDBC URL |
| `DBLENS_DB_USER` / `DBLENS_DB_PASSWORD` | `dblens` / `dblens` | Database credentials (local only) |
| `DBLENS_MAX_REQUEST_BYTES` | `2097152` (2 MiB) | Largest accepted request body |
| `DBLENS_MAX_JSON_DEPTH` | `1000` | Deepest accepted JSON nesting |
| `DBLENS_MAX_PLAN_NODES` | `20000` | Most nodes accepted in one plan |
| `DBLENS_CORS_ALLOWED_ORIGINS` | `http://localhost:5173` | Browser origins allowed to call the API directly |
| `DBLENS_DEMO_LLM_PROVIDER` / `_MODEL` / `_KEY` | `GROQ` / none / none | Optional free AI demo on your key (see docs/AI.md) |
| `DBLENS_DEMO_PER_CLIENT_DAILY` / `_GLOBAL_DAILY` | `5` / `300` | Demo limits |
| `DBLENS_AI_ALLOW_CUSTOM_ENDPOINTS` | `false` (`true` in Compose) | Let the server call Ollama/custom URLs; self-hosting only |

## Using it

1. Run your query with `EXPLAIN (ANALYZE, BUFFERS, FORMAT JSON) SELECT ...;` in psql or any SQL client.
   `EXPLAIN ANALYZE` executes the query, so use a non-production copy for statements that change data.
2. Open **Query Analyzer**, paste the output (JSON copied from psql's default output, with `+` at line ends,
   works too) and click **Analyze**. Or click **Load sample plan**.
3. You get execution time, cost and rows; every plan node with estimated vs actual rows, loops, time and share
   of time; findings (row misestimates, wasteful scans, repeated work, disk spills, disk reads, hotspots), each
   with its evidence and limitations; and copyable `CREATE INDEX` suggestions with their trade-offs. DBLens never
   runs any SQL.
4. Explore the interactive graph: zoom, pan, collapse subtrees and click an operation for its full details.
   **Open full view** for large plans. Recent analyses are kept in **Plan History**, in this browser only. Give
   an analysis a name (optional) to find it later and to pick it on Compare Plans; otherwise it's named after its
   top operation, tables and time.
5. **Compare Plans**: paste the plan before and after a change (or pick from history, or load one of the real
   examples) to see the verdict, metric changes with noise thresholds, which operations changed, appeared or
   disappeared, and which findings were resolved or introduced, with both graphs side by side.
6. **Export**: copy or download any analysis or comparison as a Markdown report for a pull request, issue or
   ticket (optionally with table, column and index names hidden), or download the full result as JSON.
7. Optional AI, using the free demo (if the server offers it), your own Groq/Gemini/OpenAI key, or Ollama on your
   computer. Names are anonymized before sending by default, and every number in an answer is checked against the
   plan. See [docs/AI.md](docs/AI.md).
   - **Explain**: the plan, an operation, a finding or an index recommendation in plain language.
   - **Ask the plan**: chat with the plan; the AI looks up operations, findings and recommendations before it
     answers and shows what it looked at.
   - **Second opinion**: an AI review of the findings and index recommendations, with any proposed index checked
     against the columns the plan shows.
   - **Explain the change** (on Compare Plans): why the after plan is faster or slower, built on the comparison.
   - `scripts/scorecard.sh` measures all of this on the real fixtures (valid JSON, numbers not in the plan,
     leaks, latency).

API example:

```bash
curl -s localhost:8080/api/v1/plans/analyze -H 'Content-Type: application/json' \
  -d @<(jq -n --rawfile p fixtures/postgres/hash-join.json '{plan: $p}') | jq '.metrics'
```

## Deploying

**Live demo: https://dblens-mghd.onrender.com**

DBLens deploys for free on Render with the included Blueprint (`render.yaml`): a static frontend and a
Docker backend without a database, kept awake by a scheduled ping so there are no cold starts. Step by
step: [docs/DEPLOY.md](docs/DEPLOY.md).

## Architecture

A modular monolith: Spring Boot (Java 21) + React (TypeScript, Vite, Tailwind) + PostgreSQL.
See [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) for modules, API contract, schema and the reasoning behind
each decision.

## Roadmap

| PR | Milestone | Status |
|---|---|---|
| 1 | Project foundation: Spring Boot, React, Compose, health endpoint, CI | Done |
| 2 | PostgreSQL JSON plan parser with real fixtures, analyze endpoint | Done |
| 3 | Deterministic analyzer and index recommendations | Done |
| 4 | Interactive plan visualization (React Flow), local history | Done |
| 5 | Optional grounded AI explanations (Groq, Gemini, OpenAI, Ollama; demo or own key) | Done |
| 5b | "Ask the plan" tool-calling agent, AI second opinion with column check, evaluation scorecard | Done |
| 6 | Before/after plan comparison with an AI summary of the change | Done |
| 7 | Public release: free deployment on Render (done), Markdown/JSON export (done), sharing, security review | In progress |
| 8 | CLI, MCP server, agent integrations | After the core is stable |

## License

[MIT](LICENSE)
