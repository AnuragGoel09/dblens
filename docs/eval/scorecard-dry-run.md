# DBLens AI scorecard

Canned · `canned` · 2026-12-14 · 18 real PostgreSQL 16 plans

> Dry run with a canned model: checks the pipeline and anonymization only, not answer quality.

All numbers below were measured by this run. "Numbers not in plan" counts numbers in answers that DBLens could not find in the plan or its analysis; they are flagged to the user, never hidden. "Leaks" counts real table, column, index or value names found in what was sent to the model.

## Summary

| Task | Runs | Succeeded | Valid JSON | Answers with every number in the plan | Unknown operation ids | Leaks | Median latency | Avg model calls |
|---|---|---|---|---|---|---|---|---|
| explain | 18 | 18 | 18/18 (100%) | 18/18 (100%) | 0 | 0 | 0.0 s | 1.0 |
| review | 18 | 18 | 18/18 (100%) | 18/18 (100%) | 0 | 0 | 0.0 s | 1.0 |
| ask | 18 | 18 | 18/18 (100%) | 18/18 (100%) | 0 | 0 | 0.0 s | 1.0 |

## Per plan

| Plan | Task | Result | Numbers not in plan | Unknown ids | Leaks | Lookups | Latency | Notes |
|---|---|---|---|---|---|---|---|---|
| aggregate-subplans | explain | ok | 0 | 0 | 0 | – | 0.1 s | 0 facts, 0 hypotheses |
| aggregate-subplans | review | ok | 0 | 0 | 0 | – | 0.0 s | 0/1 findings reviewed |
| aggregate-subplans | ask | ok | 0 | 0 | 0 | 0 | 0.0 s | 1 operations cited |
| analyze-no-buffers | explain | ok | 0 | 0 | 0 | – | 0.0 s | 0 facts, 0 hypotheses |
| analyze-no-buffers | review | ok | 0 | 0 | 0 | – | 0.0 s | 0/1 findings reviewed |
| analyze-no-buffers | ask | ok | 0 | 0 | 0 | 0 | 0.0 s | 1 operations cited |
| bitmap-heap-scan | explain | ok | 0 | 0 | 0 | – | 0.0 s | 0 facts, 0 hypotheses |
| bitmap-heap-scan | review | ok | 0 | 0 | 0 | – | 0.0 s | 0/0 findings reviewed |
| bitmap-heap-scan | ask | ok | 0 | 0 | 0 | 0 | 0.0 s | 1 operations cited |
| correlated-subplan | explain | ok | 0 | 0 | 0 | – | 0.0 s | 0 facts, 0 hypotheses |
| correlated-subplan | review | ok | 0 | 0 | 0 | – | 0.0 s | 0/1 findings reviewed |
| correlated-subplan | ask | ok | 0 | 0 | 0 | 0 | 0.0 s | 1 operations cited |
| estimates-only | explain | ok | 0 | 0 | 0 | – | 0.0 s | 0 facts, 0 hypotheses |
| estimates-only | review | ok | 0 | 0 | 0 | – | 0.0 s | 0/1 findings reviewed |
| estimates-only | ask | ok | 0 | 0 | 0 | 0 | 0.0 s | 1 operations cited |
| hash-batches-spill | explain | ok | 0 | 0 | 0 | – | 0.0 s | 0 facts, 0 hypotheses |
| hash-batches-spill | review | ok | 0 | 0 | 0 | – | 0.0 s | 0/2 findings reviewed |
| hash-batches-spill | ask | ok | 0 | 0 | 0 | 0 | 0.0 s | 1 operations cited |
| hash-join | explain | ok | 0 | 0 | 0 | – | 0.0 s | 0 facts, 0 hypotheses |
| hash-join | review | ok | 0 | 0 | 0 | – | 0.0 s | 0/2 findings reviewed |
| hash-join | ask | ok | 0 | 0 | 0 | 0 | 0.0 s | 1 operations cited |
| index-only-scan | explain | ok | 0 | 0 | 0 | – | 0.0 s | 0 facts, 0 hypotheses |
| index-only-scan | review | ok | 0 | 0 | 0 | – | 0.0 s | 0/0 findings reviewed |
| index-only-scan | ask | ok | 0 | 0 | 0 | 0 | 0.0 s | 1 operations cited |
| index-scan-filter | explain | ok | 0 | 0 | 0 | – | 0.0 s | 0 facts, 0 hypotheses |
| index-scan-filter | review | ok | 0 | 0 | 0 | – | 0.0 s | 0/1 findings reviewed |
| index-scan-filter | ask | ok | 0 | 0 | 0 | 0 | 0.0 s | 1 operations cited |
| index-scan | explain | ok | 0 | 0 | 0 | – | 0.0 s | 0 facts, 0 hypotheses |
| index-scan | review | ok | 0 | 0 | 0 | – | 0.0 s | 0/0 findings reviewed |
| index-scan | ask | ok | 0 | 0 | 0 | 0 | 0.0 s | 1 operations cited |
| merge-join | explain | ok | 0 | 0 | 0 | – | 0.0 s | 0 facts, 0 hypotheses |
| merge-join | review | ok | 0 | 0 | 0 | – | 0.0 s | 0/1 findings reviewed |
| merge-join | ask | ok | 0 | 0 | 0 | 0 | 0.0 s | 1 operations cited |
| nested-loop-many-loops | explain | ok | 0 | 0 | 0 | – | 0.0 s | 0 facts, 0 hypotheses |
| nested-loop-many-loops | review | ok | 0 | 0 | 0 | – | 0.0 s | 0/2 findings reviewed |
| nested-loop-many-loops | ask | ok | 0 | 0 | 0 | 0 | 0.0 s | 1 operations cited |
| nested-loop | explain | ok | 0 | 0 | 0 | – | 0.0 s | 0 facts, 0 hypotheses |
| nested-loop | review | ok | 0 | 0 | 0 | – | 0.0 s | 0/0 findings reviewed |
| nested-loop | ask | ok | 0 | 0 | 0 | 0 | 0.0 s | 1 operations cited |
| parallel-seq-scan | explain | ok | 0 | 0 | 0 | – | 0.0 s | 0 facts, 0 hypotheses |
| parallel-seq-scan | review | ok | 0 | 0 | 0 | – | 0.0 s | 0/1 findings reviewed |
| parallel-seq-scan | ask | ok | 0 | 0 | 0 | 0 | 0.0 s | 1 operations cited |
| row-misestimate | explain | ok | 0 | 0 | 0 | – | 0.0 s | 0 facts, 0 hypotheses |
| row-misestimate | review | ok | 0 | 0 | 0 | – | 0.0 s | 0/2 findings reviewed |
| row-misestimate | ask | ok | 0 | 0 | 0 | 0 | 0.0 s | 1 operations cited |
| seq-scan-filter | explain | ok | 0 | 0 | 0 | – | 0.0 s | 0 facts, 0 hypotheses |
| seq-scan-filter | review | ok | 0 | 0 | 0 | – | 0.0 s | 0/1 findings reviewed |
| seq-scan-filter | ask | ok | 0 | 0 | 0 | 0 | 0.0 s | 1 operations cited |
| sort-external-disk | explain | ok | 0 | 0 | 0 | – | 0.0 s | 0 facts, 0 hypotheses |
| sort-external-disk | review | ok | 0 | 0 | 0 | – | 0.0 s | 0/2 findings reviewed |
| sort-external-disk | ask | ok | 0 | 0 | 0 | 0 | 0.0 s | 1 operations cited |
| verbose-settings | explain | ok | 0 | 0 | 0 | – | 0.0 s | 0 facts, 0 hypotheses |
| verbose-settings | review | ok | 0 | 0 | 0 | – | 0.0 s | 0/2 findings reviewed |
| verbose-settings | ask | ok | 0 | 0 | 0 | 0 | 0.0 s | 1 operations cited |

