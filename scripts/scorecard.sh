#!/usr/bin/env bash
# Runs the AI evaluation scorecard (dev.dblens.eval.Scorecard) inside the backend image, against the
# provider configured in .env (DBLENS_DEMO_LLM_*) or DBLENS_EVAL_* variables. Writes docs/eval/scorecard.md.
#
#   scripts/scorecard.sh                      # every fixture, explain + review + ask
#   scripts/scorecard.sh --limit 6 --tasks ask
#   scripts/scorecard.sh --dry-run            # no key needed: pipeline and anonymization check only
#
# Free tiers have small per-minute limits, so requests are paced (--pause, default 3 s).
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p docs/eval
out=docs/eval/scorecard.md
case " $* " in *" --dry-run "*) out=docs/eval/scorecard-dry-run.md ;; esac

docker compose build backend >&2
docker compose run --rm --no-deps -T \
  -v "$PWD/fixtures:/fixtures:ro" \
  -e DBLENS_EVAL_PROVIDER -e DBLENS_EVAL_MODEL -e DBLENS_EVAL_API_KEY -e DBLENS_EVAL_BASE_URL \
  --entrypoint java backend \
  -Dloader.main=dev.dblens.eval.Scorecard -cp /app/app.jar \
  org.springframework.boot.loader.launch.PropertiesLauncher \
  /fixtures/postgres "$@" > "$out"
echo "Wrote $out" >&2
