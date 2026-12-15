# PR 3 — Deterministic analyzer and index recommendations

Branch: `feature/pr3-analyzer` (based on `feature/pr2-plan-parser`)

## Summary

Adds a rule-based performance analyzer and conservative index recommendations, with no AI and no database
access. Every finding comes from values in the plan, with its evidence, a suggested investigation and its
limitations. The Analyzer page now shows findings, copyable index SQL, and highlights affected nodes in the
plan tree.

## Rules

| Rule id | Fires when | Severity |
|---|---|---|
| `row-misestimate` | Estimated and actual rows differ ≥ 10× and by ≥ 1,000 rows in total. Reported only where the error originates, not on every ancestor that inherits it. Overestimates below a `Limit` are ignored (expected). | Warning at ≥ 100×, else Info |
| `seq-scan-filter-discards-rows` | A Seq Scan reads ≥ 10,000 rows and its filter discards ≥ 90% | Warning at ≥ 100,000 rows or ≥ 20% of time, else Info |
| `index-scan-filter-discards-rows` | An Index / Index Only / Bitmap Heap Scan's filter discards ≥ 90% of ≥ 10,000 fetched rows (index covers only part of the condition) | Warning at ≥ 20% of time, else Info |
| `nested-loop-repeated-inner` | A nested loop's inner side runs ≥ 1,000 times and (when timed) takes ≥ 30% of time | Warning if the inner side is a Seq Scan or the outer estimate was off ≥ 10×; Info if it was a deliberate, well-estimated choice |
| `subplan-per-row` | A correlated subquery (SubPlan) runs ≥ 1,000 times | Warning at ≥ 30% of time, else Info |
| `cte-mostly-unused` | A materialized CTE computes ≥ 10,000 rows and its CTE Scans use at most 10% of them: rows their filters keep, capped by the rows of the join each scan feeds (an upper bound, so the finding says "at most"). Added after a reported 21 s plan; see `fixtures/reported/`. | Warning if computing the CTE takes ≥ 30% of time, else Info |
| `disk-spill` | Sort on disk, Hash Batches > 1, HashAgg spill, or ≥ 128 temp blocks (1 MB) written by the node itself. A Hash Join's spill is reported once, on its Hash; a CTE Scan's spill gets CTE-specific advice. | Warning |
| `high-disk-reads` | ≥ 10,000 shared blocks read outside the buffer cache (or ≥ 1,000 and ≥ 50% of accesses); names the nodes reading most | Warning at ≥ 100,000, else Info |
| `slow-execution` | Execution ≥ 1 s | Critical at ≥ 10 s, else Warning |
| `time-hotspot` | A node spends ≥ 40% of execution time itself (queries ≥ 10 ms, reliable timings only, top 2) | Info |
| `limited-input` | No ANALYZE, TIMING OFF, or no BUFFERS: says which checks couldn't run | Info |

Thresholds live in `AnalyzerThresholds.DEFAULT`.

A CTE's work is counted once. PostgreSQL reports the time and buffers of computing a CTE both in its InitPlan
and inside the CTE Scan that first reads it, so `PlanContext` subtracts the CTE's numbers from its scans (the
slowest scan first). Misestimates on a CTE Scan say that ANALYZE can't help, because PostgreSQL keeps no
statistics on a CTE's result, and point out when the estimate is exactly the 0.5% default.

## Index recommendations

Built only from `seq-scan-filter-discards-rows`, `index-scan-filter-discards-rows` and
`nested-loop-repeated-inner` (Seq Scan inner side). Rules:

- The condition must be ANDed simple comparisons (`=`, `IS NULL`, `= ANY(...)`, `<`, `<=`, `>`, `>=`,
  join keys). Any OR, function, arithmetic, LIKE or subquery means **no recommendation** rather than a guess.
- Column order: equality and join columns first, then at most one range column, at most 3 columns.
- Output is `CREATE INDEX CONCURRENTLY ...` text with rationale, trade-offs (write overhead, storage,
  CONCURRENTLY constraints), caveats (check existing indexes; partial-index option) and confidence. It is never
  executed. The same index from several findings is merged.
- It never claims an index is "missing" because a sequential scan exists.

## Decisions

- **Self time is derived carefully.** Inclusive time is per-loop time × loops; below a Gather, loops are
  divided by the number of processes (they run concurrently). InitPlans are not subtracted from their parent,
  because PostgreSQL counts their time where the result is used.
- **Imprecise timings are flagged, not trusted.** PostgreSQL prints per-loop times to 0.001 ms. A node run
  1,999 times at ~0.001 ms has rounding error as large as its value; such nodes get `timingPrecise: false`
  and time-based findings skip them. Found on the real `correlated-subplan` fixture.
- **Findings are sorted** by severity, then by the share of time spent in the nodes involved.
- **Layering enforced by ArchUnit:** `plan` ← `analysis` ← `recommendation`, none of them depending on Spring.
- **The analyzer output is structured** (rule ids, evidence values, node ids) so PR 5 can give it to an LLM as
  grounded context, and the graph (PR 4) can colour nodes from `nodeStats` and findings.

## Not in PR 3 (deferred, documented rather than silently omitted)

### AI-related (PR 5, optional and never required)

- Plain-language explanations of findings and of the whole plan.
- Follow-up questions about an analyzed plan ("why did it choose a nested loop?").
- Query rewrite suggestions (for example turning a correlated subquery into a JOIN as actual SQL). PR 3 only
  says what kind of rewrite to consider.
- LLM-assisted ranking or summarizing of findings. The order stays deterministic.
- AI comparison of two plans in prose (the deterministic comparison is PR 6).
- When it lands, the LLM receives the analyzer's findings and evidence as context, must separate observed facts
  from hypotheses, may not invent metrics, and no AI-generated SQL is ever run.

### Other deferred items (not AI)

| Item | Why not now | Where |
|---|---|---|
| Existing indexes, table sizes, column statistics | Needs a database connection, which the MVP doesn't have | Future, opt-in |
| Testing a recommended index (hypothetical indexes via HypoPG) | Needs a database connection | Future |
| Index suggestions from `ORDER BY ... LIMIT` and from join keys of hash/merge joins | Low confidence from the plan alone; risk of misleading advice | Revisit with more evidence |
| Expression and OR-condition indexes (`lower(email)`, `a = 1 OR b = 2`) | Too easy to get wrong without the query and schema | Future |
| `CREATE STATISTICS` as generated SQL | Needs the column list and correlation, which the plan doesn't reliably show; mentioned in text | Future |
| JIT, parallelism and partitioning advice | Separate rule set | Later PR |
| CTE / Materialize / Memoize specific rules | Lower priority | Later PR |
| Configurable thresholds in the UI | API and defaults first | Settings page, later |
| Interactive graph coloured by findings | Planned | PR 4 |
| Before/after comparison | Planned | PR 6 |

## Tests

| Test | Covers |
|---|---|
| `PlanAnalyzerFixtureTest` (20) | Every rule against the real plan built to trigger it, and silence on plans where it must not fire; completeness and ordering of every finding on all 18 fixtures |
| `PlanAnalyzerSyntheticTest` (10) | Disk reads, slow / very slow execution, Limit overestimates, misestimate origin, small misestimates, nested-loop variants, never-executed nodes, missing timings |
| `IndexAdvisorTest` (9) | Single and composite indexes, equality-first order, expression → none, OR → none, join key written either way, schema, cast unwrap, low confidence, SQL shape |
| `PredicateParserTest` (11) | PostgreSQL condition syntax: casts, quoting, ANY, IS NULL, parameters, joins, quotes inside strings, unsupported forms |
| `PlanControllerTest` (updated) | findings, evidence, nodeStats and recommendation JSON |
| `ArchitectureTest` (4 rules) | Domain free of Spring; plan ← analysis ← recommendation |
| `AnalyzerPage.test.tsx`, `plan.test.ts` | Findings, evidence, limitations, SQL copy, node highlighting, empty states |

All 95 domain tests (parser, metrics, analyzer, recommendations) were run against the real fixtures during
development. The Spring, ArchUnit and frontend tests need the full dependency set and run in CI / locally.

## How to verify

```bash
cd backend && mvn verify
cd ../frontend && npm install && npm run lint && npm run typecheck && npm test
cd .. && docker compose up --build -d
# Query Analyzer → Load sample plan → Analyze: one Warning (seq scan), one Info (hotspot),
# and CREATE INDEX CONCURRENTLY idx_orders_status ON orders (status);
```

## Suggested commit message

```
feat: deterministic analyzer and index recommendations (PR 3)

- Rule-based analyzer (no AI): row misestimates, wasteful seq/index scan
  filters, repeated nested-loop inner sides and subplans, disk spills,
  disk reads, slow execution, time hotspots, limited-input notice
- Each finding has severity, confidence, evidence, suggested investigation
  and limitations; sorted by severity and time share
- Per-node self time with parallel and InitPlan handling; imprecise
  timings flagged instead of trusted
- Conservative CREATE INDEX CONCURRENTLY suggestions from simple AND
  conditions only, equality columns first, never executed
- Findings and recommendation panels, copyable SQL, highlighted plan nodes
- 5 new real PostgreSQL fixtures; deferred items (incl. AI) documented
```
