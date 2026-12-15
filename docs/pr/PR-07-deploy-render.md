# PR 7 (part 1) — Free deployment on Render

Committed on `main`.

## Summary

Makes DBLens deployable for free with no credit card and no cold starts: a Render Blueprint creates a static
frontend (never sleeps) and a free Docker backend (512 MB), and a scheduled GitHub Actions ping keeps the
backend awake. Step-by-step guide: [docs/DEPLOY.md](../DEPLOY.md).

## What's included

- **`render.yaml`**: backend (Docker, free, health check, memory-tuned `JAVA_OPTS`, smaller request
  limits, demo settings, Groq key prompted once and kept in Render) and frontend (static, SPA fallback,
  security headers, long caching for hashed assets).
- **Keep-alive**: `.github/workflows/keep-alive.yml` pings `/api/v1/health` every 10 minutes (Render
  sleeps free services after 15 idle minutes), retries while a sleeping service wakes, runs only in the main
  repository, URL overridable with the `KEEPALIVE_URL` variable. The guide adds an optional second pinger.
- **Runs without a database**: profile `nodb` turns off the datasource, JDBC and Flyway; the health check
  reports the database as `DISABLED` and the service as `UP`. Nothing in DBLens stores data on the server.
- **Fits 512 MB**: the Dockerfile reads `JAVA_OPTS`; Render sets a 60% heap, serial GC, smaller stacks, code
  cache and metaspace, exit on out-of-memory (Render restarts it), and 20 request threads.
- **Frontend and backend on different addresses**: `VITE_API_BASE_URL` at build time (empty by default, so
  Docker Compose and local development are unchanged); the backend allows the frontend's origin (CORS). A
  static-site rewrite to the backend was avoided because Render doesn't document it for POST, long AI
  requests or client addresses, and users report client IPs breaking behind it.
- **Per-visitor demo limit behind Render**: `DBLENS_DEMO_CLIENT_IP_HEADER=True-Client-IP` (set by
  Cloudflare, which fronts Render, and not forgeable by clients); `X-Forwarded-For` stays opt-in.
- **Docs**: `docs/DEPLOY.md`, README "Deploying" section and roadmap.

## Tests

- `ClientIdsTest` (3): trusted platform header first, `X-Forwarded-For` only when trusted, connection
  address otherwise.
- `HealthControllerTest` (+1): 200 with database `DISABLED`.
- Existing tests unchanged; domain tests pass.

## Part 2: export

- **`report` package (no Spring, enforced by `ArchitectureTest`)**: `MarkdownReport` renders an analysis
  (metrics table, findings with evidence and next steps, index SQL with trade-offs and caveats, and the plan
  tree in a collapsible block) or a comparison (verdict, metrics with ✅/❌, what changed, findings resolved,
  new and still present, both plans). Missing values are "n/a", never zero. Large plans list the first 200
  operations. Text is kept on one line and escaped so it can't break the Markdown.
- **Hide names**: optionally replaces table, column, index and alias names and literal values with
  placeholders, using one anonymizer for both plans of a comparison; index SQL is rebuilt from placeholders.
  Checked with the leak check on every fixture and pair.
- **API**: `POST /plans/report` and `POST /plans/compare/report` return `text/markdown`. Nothing is stored.
- **Frontend**: an Export bar on the analyzer, Plan Details and Compare: Copy Markdown, Download .md,
  Download JSON (the full result, with real names) and "Hide table, column and index names". Files are named
  after the analysis (`dblens-pending-orders-before-index.md`). Older history entries without the original
  plan text can still export JSON.
- **Tests**: `MarkdownReportTest` (7), `PlanControllerTest` (+3), `ExportBar.test.tsx` (5), `report.test.ts`
  (3), `download.test.ts` (2).

## Still to come in PR 7

Opt-in sharing, and a security review of the public instance.
