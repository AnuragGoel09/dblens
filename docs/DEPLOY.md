# Deploying DBLens for free (Render)

DBLens runs on Render's free tier with no credit card: the frontend as a static site (free, never sleeps)
and the backend as a free Docker web service (512 MB). Free web services sleep after 15 minutes without
traffic and take about a minute to wake, so a scheduled ping keeps the backend awake and visitors never
wait for a cold start.

```
browser ──► dblens.onrender.com (static site, React)
        └─► dblens-api.onrender.com/api/v1/... (Spring Boot, no database)
                ▲
GitHub Actions ─┘ ping every 10 min (.github/workflows/keep-alive.yml)
```

The live instance runs at **https://dblens-mghd.onrender.com** (API: `https://dblens-api-owus.onrender.com`;
Render added the suffixes because the plain names were taken). Everything is in [`render.yaml`](../render.yaml). DBLens stores nothing on the server, so the backend runs
without a database (profile `nodb`; the health check reports the database as `DISABLED`).

## 1. Push the repository to GitHub

```bash
git push -u origin main
```

## 2. Create the services from the Blueprint

1. Sign in at [render.com](https://render.com) with GitHub (no card needed).
2. **New → Blueprint**, pick the `dblens` repository. Render reads `render.yaml` and shows two services:
   `dblens-api` (Docker, free) and `dblens` (static site).
3. Paste your Groq API key when asked for `DBLENS_DEMO_LLM_KEY` (Render asks only this first time; change
   it later under the service's **Environment**). It stays in Render's settings, never in the repository.
4. **Apply**. The first build takes several minutes (Maven and npm downloads).

Service names are global on Render. If `dblens` or `dblens-api` is taken, Render adds a suffix
(for example `dblens-api-x1y2.onrender.com`). Then set:

- `dblens-api` → **Environment** → `DBLENS_CORS_ALLOWED_ORIGINS` = the static site's URL;
- `dblens` → **Environment** → `VITE_API_BASE_URL` = the backend's URL (then **Manual Deploy**, because
  it's baked into the build);
- GitHub → **Settings → Secrets and variables → Actions → Variables** → `KEEPALIVE_URL` =
  `https://<backend>.onrender.com/api/v1/ping`.

Better: put the real URLs into `render.yaml` and push. Render applies the Blueprint on every push, so values
changed only in the dashboard are overwritten by the file.

## 3. Keep the backend awake

Use an external pinger as the main keep-alive: GitHub's scheduled workflows are best-effort, and in practice
the schedule here produced no runs for hours after it was added. The workflow
`.github/workflows/keep-alive.yml` pings the health endpoint about every 10 minutes as a backup. After the
first push, open the repository's **Actions** tab, select **Keep demo awake** and click **Run workflow** once
to check it (enable workflows if GitHub asks).

GitHub may delay scheduled runs when it's busy, and it pauses scheduled workflows in a public repository
after 60 days without commits. A second free pinger covers both:

- **cron-job.org** (free, no card): create a job for `https://dblens-api-owus.onrender.com/api/v1/ping`, every
  10 minutes. Use `/ping`, not `/health`: it answers 204 with no body, and cron-job.org marks jobs whose
  responses are too big as "Failed (output too large)"; or
- **UptimeRobot** (free): an HTTP monitor on the same `/ping` URL every 5 minutes, which also gives an uptime
  page.

Render's free plan includes 750 instance hours a month per workspace. One service kept awake uses up to
744 hours in a 31-day month, so keep only this one free web service running in the workspace.

## 4. Check it

- Open `https://dblens.onrender.com`: the sidebar should say **Backend online**.
- **Query Analyzer → Load sample plan → Analyze**, then **AI analysis → Explain**.
- `https://dblens-api.onrender.com/api/v1/health` returns `{"status":"UP", …, "database":{"status":"DISABLED"}}`.

Every push to `main` redeploys both services.

## Limits and safety on the public instance

- Plans up to 1 MiB and 10,000 operations (`DBLENS_MAX_REQUEST_BYTES`, `DBLENS_MAX_PLAN_NODES`).
- Free AI demo: 5 requests per visitor and 200 in total per day. Visitors are told apart by `True-Client-IP`,
  which Cloudflare sets in front of Render and clients can't forge (`X-Forwarded-For` can be).
- Custom AI endpoints are off, so the server can't be made to call arbitrary URLs.
- The JVM is sized for 512 MB (`JAVA_OPTS` in `render.yaml`) and restarts cleanly if memory runs out.
- Render's free services are meant for demos, not production. For an always-on instance without the ping,
  a paid instance or a VM (see `docker-compose.yml`) works with the same images.

## Usage counts (optional)

The public demo can count page views and three events (`plan-analyzed`, `plans-compared`, `ai-used`)
with [GoatCounter](https://www.goatcounter.com), which is free for non-commercial use, sets no cookies
and stores no personal data. Nothing from a plan is ever sent: only the page path (with saved-analysis
ids replaced by `:id`) and the event name. It is off unless the build has a site code, so self-hosted
copies count nothing.

1. Create a site at goatcounter.com and note its code (the `dblens` in `dblens.goatcounter.com`).
2. In its settings, enable **Allow adding visitor counts on your website**, so the landing page can show
   "N plans analyzed on the public demo so far". The counter appears only once the count reaches
   `VITE_USAGE_MIN_COUNT` (default 500) and stays hidden if GoatCounter can't be reached. GoatCounter
   caches counts for up to four hours.
3. In Render, open the `dblens` static site → **Environment**, set `VITE_GOATCOUNTER_CODE` to the code
   (and optionally `VITE_USAGE_MIN_COUNT`), then redeploy. GoatCounter skips localhost, so local runs
   aren't counted.

