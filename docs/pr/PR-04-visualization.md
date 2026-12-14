# PR 4 — Interactive execution-plan visualization

Branch: `feature/pr4-visualization` (based on `feature/pr3-analyzer`)

## Summary

Turns the analyzed plan into an interactive graph (React Flow) with a detail panel for the selected
operation, adds a full-size Plan Details page, and keeps an analysis history in the browser. Frontend
only; the API is unchanged (everything needed was already in the PR 2/3 response).

## What's included

- **Plan graph** (`components/graph/`): top-down tree, zoom, pan, minimap, fit to view. Each operation is a
  card with its type, table and index, time, share of time, actual vs estimated rows, finding severity and a
  bar showing its share.
  - **Colour = where the work is**: red at ≥ 40%, amber at ≥ 15% of execution time spent in the node itself.
    Uses self time only when PostgreSQL's timings are reliable (`timingPrecise`). For estimate-only plans, uses
    the node's own share of the planner's total cost, labelled "cost" so it isn't mistaken for time.
  - **Edges** point from each operation to the one consuming its rows, labelled with rows (prefixed "~" when
    only estimated) and thicker for more rows (log scale).
  - **Collapse / expand** subtrees; collapsed nodes show how many operations are hidden.
  - Plans over 1,500 operations aren't drawn; the plan structure list stays available.
- **Node detail panel**: rows (estimated, actual per loop and across loops, removed by filter), time (per
  loop, including children, this node only, with an "approximate" warning for rounded timings), cost,
  buffers, every PostgreSQL detail key, and the findings about this node. Missing values read
  "not available". The first node with a finding is selected by default.
- **Plan Details page** (`/app/plans/:id`): full-height explorer plus findings and recommendations, loaded
  from local history.
- **Plan History page**: the last 20 analyses kept in this browser (localStorage), with open, delete and
  clear all. Nothing is uploaded; the page warns that plans can reveal schema names.
- The indented plan structure list remains as an accessible, text-only alternative to the graph.

## Decisions

- **Layout and graph building are plain TypeScript** (`lib/planLayout.ts`, `lib/planGraph.ts`), independent
  of React Flow. They are unit tested without a browser and were checked against all 18 real fixtures (no
  overlapping nodes, correct collapse counts, heat on the expected nodes). React Flow only renders the result.
- **Own tidy-tree layout instead of dagre/elk.** Plans are trees, so a 60-line layout (parents centred over
  children, no sibling overlap) is enough and avoids another dependency.
- **Local history instead of server storage**, consistent with the privacy model: the server still stores
  nothing. Storage failures (private mode, quota) degrade to "no history"; history is capped at 20 entries and
  ~3 MB, and a single oversized analysis isn't stored.
- **React Flow attribution kept**, as its licence asks for non-subscribers.

## Not in PR 4

| Item | Where |
|---|---|
| AI explanations in the node panel ("why is this slow?") | PR 5 (optional) |
| Comparing two plans side by side in the graph | PR 6 |
| Export graph as image, shareable links | PR 7 (export/sharing) |
| Search/filter nodes in very large plans; keyboard navigation between nodes | Later |
| Turning history off in Settings | Settings work, later |
| Server-side history | Not planned (privacy model) |

## Tests

| Test | Covers |
|---|---|
| `planLayout.test.ts` (4) | origin, rows per depth, parent centring, no overlaps with uneven subtrees |
| `planGraph.test.ts` (9) | nodes/edges, time heat, cost fallback, severity, collapse, edge rows/labels, edge width, InitPlan cost |
| `history.test.ts` (7) | save/load order, severity summary, de-duplication, cap, oversized entry, delete/clear, corrupted storage |
| `plan.test.ts` (3) | node descriptions, traversal, worst severity |
| `NodeDetailPanel.test.tsx` (4) | empty state, full details, "not available", approximate warning |
| `HistoryAndDetails.test.tsx` (4) | history list/delete, details page with graph, missing analysis |
| `AnalyzerPage.test.tsx` (+1) | graph shown, full-view link, saved to history |

The 23 pure tests (layout, graph, history, helpers) were run during development, and the graph model was checked
against all 18 real fixtures. The React and React Flow component tests need `npm install` and run locally / in CI.
`test/setup.ts` adds the jsdom mocks React Flow's testing guide recommends.

## How to verify

```bash
cd frontend && npm install && npm run lint && npm run typecheck && npm test
cd .. && docker compose up --build -d
# Query Analyzer → Load sample plan → Analyze → graph appears; click nodes; collapse "Hash";
# "Open full view"; then Plan History lists the analysis.
```

## Suggested commit message

```
feat: interactive execution-plan graph and local history (PR 4)

- React Flow plan graph: zoom, pan, minimap, collapsible subtrees; nodes
  coloured by reliable self-time share (or cost share for estimate-only
  plans); edges labelled and sized by rows
- Node detail panel: rows, time, cost, buffers, PostgreSQL details and
  findings, with "not available" for missing values
- Plan Details page and Plan History page backed by browser-only storage
- Framework-free tidy-tree layout and graph model with unit tests
```
