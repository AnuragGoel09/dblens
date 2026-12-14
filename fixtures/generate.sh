#!/usr/bin/env bash
# Regenerates the real PostgreSQL EXPLAIN JSON fixtures in fixtures/postgres/.
#
# Usage:
#   PSQL="psql -h localhost -U postgres -d postgres" fixtures/generate.sh
#   # or against the Compose database:
#   PSQL="docker compose exec -T postgres psql -U dblens -d dblens" fixtures/generate.sh
#
# Creates and drops its own schema (dblens_fixture). Timings differ on every run; tests assert on
# structure and on relationships between values, never on exact timings.
set -euo pipefail

cd "$(dirname "$0")"
PSQL=${PSQL:-psql}
OUT=postgres
mkdir -p "$OUT"

$PSQL -q -v ON_ERROR_STOP=1 < schema.sql

# capture <file> <session settings> <explain options> <query>
capture() {
  local file=$1 settings=$2 options=$3 query=$4
  $PSQL -q -At -v ON_ERROR_STOP=1 <<SQL > "$OUT/$file"
SET search_path = dblens_fixture;
SET max_parallel_workers_per_gather = 0;
SET jit = off;
$settings
EXPLAIN ($options) $query;
SQL
  echo "wrote $OUT/$file"
}

FULL="ANALYZE, BUFFERS, FORMAT JSON"

capture seq-scan-filter.json "" "$FULL" \
  "SELECT id, total FROM orders WHERE status = 'pending'"

capture index-scan.json "" "$FULL" \
  "SELECT * FROM orders WHERE id = 4242"

capture index-only-scan.json "" "$FULL" \
  "SELECT id FROM orders WHERE id BETWEEN 1000 AND 1100"

capture bitmap-heap-scan.json "SET enable_indexscan = off;" "$FULL" \
  "SELECT * FROM orders WHERE customer_id IN (17, 4242, 9001)"

capture hash-join.json "" "$FULL" \
  "SELECT o.id, c.email FROM orders o JOIN customers c ON c.id = o.customer_id WHERE o.status = 'pending'"

capture nested-loop.json "SET enable_hashjoin = off; SET enable_mergejoin = off;" "$FULL" \
  "SELECT o.id, c.email FROM customers c JOIN orders o ON o.customer_id = c.id WHERE c.id < 50"

capture merge-join.json "SET enable_hashjoin = off; SET enable_nestloop = off;" "$FULL" \
  "SELECT o.id, c.email FROM orders o JOIN customers c ON c.id = o.customer_id"

capture sort-external-disk.json "SET work_mem = '64kB';" "$FULL" \
  "SELECT * FROM orders ORDER BY total DESC"

capture aggregate-subplans.json "" "$FULL" \
  "SELECT c.country, count(*) AS orders, sum(o.total) AS revenue,
          (SELECT max(total) FROM orders) AS biggest
     FROM orders o JOIN customers c ON c.id = o.customer_id
    WHERE o.total > (SELECT avg(total) FROM orders)
    GROUP BY c.country ORDER BY revenue DESC"

capture parallel-seq-scan.json \
  "SET max_parallel_workers_per_gather = 2; SET parallel_setup_cost = 0; SET parallel_tuple_cost = 0; SET min_parallel_table_scan_size = 0;" \
  "$FULL" \
  "SELECT count(*) FROM orders WHERE total > 250"

capture estimates-only.json "" "FORMAT JSON" \
  "SELECT o.id, c.email FROM orders o JOIN customers c ON c.id = o.customer_id WHERE o.status = 'pending'"

capture analyze-no-buffers.json "" "ANALYZE, FORMAT JSON" \
  "SELECT * FROM orders WHERE customer_id = 4242"

capture verbose-settings.json "SET work_mem = '1MB';" "ANALYZE, BUFFERS, VERBOSE, SETTINGS, FORMAT JSON" \
  "SELECT customer_id, count(*) FROM orders GROUP BY customer_id"

# ---- Plans that should trigger specific analyzer rules (PR 3) ----

# Planner assumes 0.5% selectivity for "id % 50 = 0" and multiplies it with status: ~20 estimated, 4,000 actual.
capture row-misestimate.json "" "$FULL" \
  "SELECT id, total FROM orders WHERE status = 'pending' AND id % 50 = 0"

# Inner side executed once per customer: thousands of loops.
capture nested-loop-many-loops.json "SET enable_hashjoin = off; SET enable_mergejoin = off;" "$FULL" \
  "SELECT o.id, c.email FROM customers c JOIN orders o ON o.customer_id = c.id WHERE c.id < 5000"

# Correlated subquery: the SubPlan runs once per outer row.
capture correlated-subplan.json "" "$FULL" \
  "SELECT c.id, (SELECT count(*) FROM orders o WHERE o.customer_id = c.id) AS n FROM customers c WHERE c.id < 2000"

# Hash table does not fit in work_mem: multiple batches written to temp files.
capture hash-batches-spill.json "SET work_mem = '64kB';" "$FULL" \
  "SELECT o.id, c.email FROM orders o JOIN customers c ON c.id = o.customer_id"

# Index used for one predicate, the other filtered row by row.
capture index-scan-filter.json "SET enable_seqscan = off; SET enable_bitmapscan = off;" "$FULL" \
  "SELECT * FROM orders WHERE customer_id BETWEEN 1 AND 4000 AND status = 'pending'"

# psql's default aligned output (with "+" continuation markers), as people copy it from a terminal.
mkdir -p input-formats
$PSQL -q -v ON_ERROR_STOP=1 <<SQL > input-formats/psql-aligned-output.txt
SET search_path = dblens_fixture;
EXPLAIN (ANALYZE, BUFFERS, FORMAT JSON) SELECT * FROM orders WHERE id = 4242;
SQL
echo "wrote input-formats/psql-aligned-output.txt"

# The frontend bundles one plan for its "Load sample plan" button.
cp "$OUT/hash-join.json" ../frontend/src/samples/hash-join.json
echo "copied hash-join.json to frontend/src/samples/"

$PSQL -q -c "DROP SCHEMA dblens_fixture CASCADE"
