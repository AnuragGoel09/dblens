# PR 1 — Project foundation

Branch: `feature/pr1-project-foundation`

## Implementation plan

1. Root: README, MIT license, `.gitignore`, `.editorconfig`, `.env.example`, architecture doc.
2. Backend: Spring Boot 3.5 / Java 21 Maven project with web, validation, JDBC, Flyway and PostgreSQL.
   - `GET /api/v1/health` with real database check (200 UP / 503 DOWN).
   - Problem Details error handling; stack traces never returned.
   - Request-size limit filter (2 MiB; also catches chunked bodies) and Jackson nesting/size limits,
     so the security foundation is in place before plan parsing accepts user JSON in PR 2.
   - Flyway baseline migration.
   - Unit tests (no Spring context where possible) and Testcontainers integration test.
3. Frontend: Vite + React 19 + TypeScript + Tailwind v4 + React Router + TanStack Query.
   - Landing page (hero, preview, features, how it works, example input, GitHub/docs CTAs).
   - Dashboard shell with the spec's sidebar; analyzer workspace with honest empty states and live
     backend status. No fake metrics.
   - Routes for every page in the spec; unbuilt ones show what they will contain and which PR delivers it.
   - Vitest + Testing Library tests; ESLint flat config.
4. Infrastructure: Dockerfiles (multi-stage, non-root backend), nginx serving the SPA and proxying `/api`,
   Docker Compose with health-gated startup, GitHub Actions CI (backend verify, frontend
   lint/typecheck/test/build, Compose smoke test).

## PR description

### Summary

Sets up the DBLens modular monolith: a Spring Boot 3.5 (Java 21) API, a React + TypeScript frontend and
PostgreSQL, runnable with `docker compose up --build`, with CI for all three.

### What's included

- **API:** `GET /api/v1/health` reports service version and database reachability (503 when the
  database is down, so Docker and load balancers can rely on the status code).
- **Safety foundation:** 2 MiB request limit (also enforced for chunked uploads), JSON nesting limit of 200,
  RFC 9457 Problem Details for every error, no stack traces or exception messages in responses.
- **Database:** Flyway baseline migration. No product data is stored yet; analysis will be stateless by design
  (see `docs/ARCHITECTURE.md` §1).
- **Frontend:** landing page and dashboard shell with the spec's navigation, dark navy theme with
  purple/blue accents, responsive layout with a mobile menu, backend status indicator.
- **Infra:** multi-stage Dockerfiles, nginx SPA + `/api` proxy, health-gated Compose startup, CI workflow.
- **Docs:** README, architecture (modules, schema, API contract, UI structure, decisions).

### Architectural decisions

- **Packages, not Maven modules**, for the modular monolith. Domain packages will have no Spring imports
  (enforced with ArchUnit from PR 2) so the parser and analyzer are testable without Spring.
- **Stateless analysis.** Plans reveal schema details, so nothing is stored without explicit consent.
  This changes two suggested endpoints: explain becomes `POST /plans/explain` and stored items live under
  `/reports`. Reasoning is in the architecture doc.
- **Spring JDBC, not JPA**, until a relational model justifies it.
- **Plain textarea in PR 1;** Monaco, React Flow and Recharts come with the PRs that use them.

### Tests

| Test | Kind | Covers |
|---|---|---|
| `HealthControllerTest` | `@WebMvcTest` | 200/503 mapping, Problem Details shape, no stack trace |
| `RequestSizeLimitFilterTest` | plain JUnit | within limit, declared oversize, chunked oversize |
| `HealthEndpointIT` | Testcontainers (PostgreSQL 16) | real DB health, Flyway ran, 413 end-to-end, 404 Problem Details |
| `App.test.tsx` | Vitest | landing promises, sidebar, backend online/degraded, 404 route |
| `AnalyzerPage.test.tsx` | Vitest | no fabricated metrics, JSON feedback, Analyze disabled |
| `client.test.ts` | Vitest | API client errors, 503 health handling |

### How to verify

```bash
cd backend && mvn verify
cd ../frontend && npm install && npm run lint && npm run typecheck && npm test && npm run build
cd .. && docker compose up --build
# open http://localhost:3000 and http://localhost:8080/api/v1/health
```

### Not in this PR

Plan parsing (PR 2), analyzer (PR 3), visualization (PR 4), AI (PR 5), comparison (PR 6).

### Follow-ups

- Commit `frontend/package-lock.json` after the first `npm install`, then switch CI to `npm ci`.
- Optionally add the Maven wrapper (`mvn wrapper:wrapper`) so contributors don't need Maven installed.
- Replace the theme tokens in `frontend/src/index.css` once the visual reference image is available.

## Suggested commit message

```
feat: project foundation (PR 1)

- Spring Boot 3.5 / Java 21 backend with /api/v1/health (DB check),
  Problem Details errors, request-size and JSON-depth limits, Flyway baseline
- React 19 + TypeScript + Vite + Tailwind v4 frontend: landing page and
  dashboard shell with honest empty states and live backend status
- Dockerfiles, nginx SPA/API proxy, health-gated Docker Compose
- GitHub Actions CI: backend verify (incl. Testcontainers), frontend
  lint/typecheck/test/build, Compose smoke test
- Architecture doc: modules, schema, API contract, UI structure
```
