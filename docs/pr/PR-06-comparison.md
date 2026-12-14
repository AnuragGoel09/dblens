# PR 6 — Before/after plan comparison

Branch: `feature/pr6-comparison` (based on `feature/pr5b-ai-agent`)

## Summary

Compare two plans of the same query, before and after a change, to see what improved and what regressed:
a verdict with its basis, plan-wide metrics with noise thresholds, operations that changed, appeared or
disappeared, findings resolved or introduced, and warnings when the comparison may mislead. Deterministic and
stateless like the analyzer, with an optional AI summary of the change on top.

## What's included

- **`comparison` package (no Spring, enforced by `ArchitectureTest`)**: `PlanComparer` and `PlanComparison`.
  - Metrics: execution and planning time, cost, rows returned, shared blocks hit and read, temp blocks written,
    operation count. A metric missing from either plan is *unavailable*, never zero. Changes count only above
    a relative threshold (10% for times, 2% otherwise) and an absolute one (0.5 ms, 50 blocks), so run-to-run
    noise isn't reported as an improvement or regression.
  - Operation matching: top-down alignment of each operation's inputs by kind (scan of the same table, any
    join, any aggregate, any sort, otherwise the same node type), then a second pass pairing leftover scans of
    the same table. So "Seq Scan → Bitmap Heap Scan on orders" is one changed operation, and the new Bitmap
    Index Scan is an added one.
  - Notes per changed operation: node type, index, join type, strategy, sort method, hash batches, workers,
    disk spill starting or stopping, loops, and its own time when it moved by at least 25% and 1 ms.
  - Findings resolved / introduced / still present, matched by rule and operation (or table).
  - Verdict by execution time, or by planner cost (labelled) when there are no measured times.
  - Warnings: different tables (maybe different queries), only one plan with ANALYZE or BUFFERS, different
    row counts, single-run timing, and a cold-vs-warm cache hint.
- **Real example pairs** (`fixtures/generate-pairs.sh`, `fixtures/pairs/`), captured from PostgreSQL 16:
  adding the index DBLens recommends, more `work_mem` for a large sort, and less `work_mem` (a regression:
  the hash join spills to disk). The regression pair replaced a forced-nested-loop pair I first planned,
  which turned out to be *faster* on this data and would have been mislabelled.
- **API**: `POST /plans/compare` (both analyses plus the comparison); a parse error names the side.
  `POST /plans/compare/explain` (+ `/prepare`, `/complete` for browser-side Ollama).
- **AI summary of the change** (`ComparisonExplainer`): grounded in the comparison and the changed operations
  of both plans; ids prefixed `b…`/`a…`; one anonymizer for both plans; checked like other explanations.
- **Compare page**: paste, pick from history or load an example; swap; verdict banner; warnings; metrics table
  with directions; what changed in the plan; findings resolved/new/still present; both graphs side by side with
  linked selection; AI summary with an optional question.
- **Home page**: comparison is no longer "coming soon"; the AI section adds "Explain the change".
- **Naming analyses**, so plans are easy to tell apart in History and Compare's history picker:
  - automatic names from the plan: top operation, tables and time, e.g. "Hash Join · orders, customers ·
    13.0 ms" (cost when there are no timings). Computed when shown, so existing History entries benefit too;
  - an optional name field on the analyzer (editing it after analyzing renames the saved entry), and rename
    in History (Enter saves, Escape cancels; a blank name goes back to the automatic one). Plan Details and
    Compare use the same names. Names stay in this browser like the rest of History.

## Tests

- `PlanComparerTest` (8) on the real pairs and fixtures: index pair, both `work_mem` pairs, a plan against
  itself (no changes), join strategy change, different queries and capture options, noise thresholds,
  number formatting. Assertions are on structure, never on exact timings.
- `ComparisonExplainerTest` (3): prefixed ids, consistent placeholders, no real names, checked answer with
  restored names, opt-out.
- `LeakCheckTest`: comparison summaries for every pair and for pairs of unrelated plans leak nothing.
- `PlanControllerTest` (+3), `AiControllerTest` (+2), `ComparePage.test.tsx` (4), `ai.test.ts` (+2), home page
  assertions.
- Naming: `planName.test.ts` (5), `history.test.ts` (+1), History rename and Escape (+2), analyzer name (+1).

## How to try it

`docker compose up --build -d`, open **Compare Plans**, click **Adding an index**, then **Compare**. Then try
**Less work_mem (a regression)**, and **Explain the change with AI**.

## Commit message

```
feat: before/after plan comparison with AI summary of the change (PR 6)

- Deterministic comparison: metric changes with noise thresholds,
  operation matching, changed/added/removed operations, findings
  resolved or introduced, warnings and a verdict
- Real before/after fixture pairs from PostgreSQL 16
- POST /plans/compare; AI summary of the change grounded in the
  comparison, checked against both plans, with prefixed ids
- Compare page: examples, history, metrics, plan changes, findings,
  side-by-side graphs with linked selection, AI summary
```
