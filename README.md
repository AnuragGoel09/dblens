# DBLens

**Understand your database before it slows down.**

DBLens is a free, open-source tool that helps backend developers understand, visualize and optimize
PostgreSQL queries using execution-plan analysis, with optional AI-powered explanations.

> **Status: early development (PR 1: project foundation).** The app shell, API health check, database
> migrations, Docker Compose and CI are in place. Plan parsing arrives in PR 2. See the
> [roadmap](#roadmap).

## Principles

- **Free, no sign-up, no database connection.** Paste `EXPLAIN (FORMAT JSON)` output; that's all.
- **Never executes SQL**, neither your queries nor generated recommendations.
- **Deterministic first.** Core analysis is rule-based and works without any AI key. AI is an optional layer that
  must separate observed facts from hypotheses.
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
| `DBLENS_MAX_JSON_DEPTH` | `200` | Deepest accepted JSON nesting |
| `DBLENS_CORS_ALLOWED_ORIGINS` | `http://localhost:5173` | Browser origins allowed to call the API directly |

## Architecture

A modular monolith: Spring Boot (Java 21) + React (TypeScript, Vite, Tailwind) + PostgreSQL.
See [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) for modules, API contract, schema and the reasoning behind
each decision.

## Roadmap

| PR | Milestone | Status |
|---|---|---|
| 1 | Project foundation: Spring Boot, React, Compose, health endpoint, CI | In review |
| 2 | PostgreSQL JSON plan parser with real fixtures | Planned |
| 3 | Deterministic analyzer and index recommendations | Planned |
| 4 | Interactive plan visualization (React Flow) | Planned |
| 5 | Optional AI explanations (OpenAI-compatible, Gemini, Ollama; BYOK) | Planned |
| 6 | Before/after plan comparison | Planned |
| 7 | Public release: docs, export, sharing, security review, deployment | Planned |
| 8 | CLI, MCP server, agent integrations | After the core is stable |

## License

[MIT](LICENSE)
