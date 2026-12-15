# Fixtures

Real PostgreSQL execution plans used by the backend tests and the frontend sample. Every file in
`postgres/` was produced by PostgreSQL 16 running `fixtures/generate.sh` against the synthetic schema in
`schema.sql` (20,000 customers, 200,000 orders; no real data).

| File | What it covers |
|---|---|
| `seq-scan-filter.json` | Seq Scan with a Filter and Rows Removed by Filter |
| `index-scan.json` | Index Scan on a primary key |
| `index-only-scan.json` | Index Only Scan with Heap Fetches |
| `bitmap-heap-scan.json` | Bitmap Heap Scan + Bitmap Index Scan |
| `hash-join.json` | Hash Join with Hash child (also the frontend sample) |
| `nested-loop.json` | Nested Loop whose inner side runs 49 times (per-loop values) |
| `merge-join.json` | Merge Join over two index scans |
| `sort-external-disk.json` | Sort that spills to disk (external merge, temp blocks) |
| `aggregate-subplans.json` | Two InitPlans, HashAggregate, Sort |
| `parallel-seq-scan.json` | Gather with a parallel Seq Scan (loops = leader + workers) |
| `estimates-only.json` | Plain `EXPLAIN`: no actuals, buffers or timings |
| `analyze-no-buffers.json` | `ANALYZE` without `BUFFERS` |
| `verbose-settings.json` | `VERBOSE` and `SETTINGS`: Output lists, schema, alias, settings |
| `row-misestimate.json` | 21 rows estimated, 4,000 actual (expression in the filter) |
| `nested-loop-many-loops.json` | Nested Loop whose indexed inner side runs 4,999 times |
| `correlated-subplan.json` | Correlated subquery (SubPlan) run 1,999 times |
| `hash-batches-spill.json` | Hash Join whose hash table needs 16 batches on disk |
| `index-scan-filter.json` | Index Scan that discards 98% of fetched rows with a filter |
| `input-formats/psql-aligned-output.txt` | The same JSON as copied from psql's default output |

## Reported plans

`reported/` holds real plans that users shared because DBLens got something wrong or missed it. Table,
column, index and alias names and literal values are renamed; the structure and every number are as
PostgreSQL produced them. `ReportedPlansTest` keeps the fixed findings fixed.

| File | What it covers |
|---|---|
| `reported/cte-materialized-whole-table.json` | A CTE referenced three times aggregates 1.35M rows into 319,291 groups (spilling 881 MB), then the query keeps 3 of them. Exposed CTE time counted twice, no root-cause finding, ANALYZE advice for CTE estimates and an 8 kB "spill". |

## Regenerating

```bash
# Against the Docker Compose database
PSQL="docker compose exec -T postgres psql -U dblens -d dblens" fixtures/generate.sh

# Against any PostgreSQL
PSQL="psql -h localhost -U postgres -d postgres" fixtures/generate.sh
```

The script creates and drops its own `dblens_fixture` schema. Timings change on every run, so tests check
plan structure, which metrics are present and relationships between values, never exact timings. Row counts
are deterministic and some tests rely on them (for example 4,000 pending orders).
