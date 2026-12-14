import { useState } from "react";
import type { AnalysisResponse } from "../api/plans";
import { allNodes } from "../lib/plan";
import PlanGraphView from "./graph/PlanGraphView";
import NodeDetailPanel from "./NodeDetailPanel";

/** The plan graph with a detail panel for the selected operation. */
/**
 * Class names are passed whole (not built from parts) so Tailwind can find them in the source.
 */
export default function PlanExplorer({
  analysis,
  graphClassName = "h-[520px]",
  panelClassName = "max-h-[520px]",
  initialSelection,
}: {
  analysis: AnalysisResponse;
  graphClassName?: string;
  panelClassName?: string;
  initialSelection?: string;
}) {
  const [selectedId, setSelectedId] = useState<string | undefined>(
    initialSelection ?? analysis.findings.find((f) => f.nodeIds.length > 0)?.nodeIds[0],
  );
  const selected = selectedId ? allNodes(analysis.plan).find((n) => n.id === selectedId) : undefined;

  return (
    <div className="grid gap-4 lg:grid-cols-[minmax(0,1fr)_340px]">
      <PlanGraphView
        root={analysis.plan}
        nodeStats={analysis.nodeStats}
        findings={analysis.findings}
        selectedId={selectedId}
        onSelect={setSelectedId}
        className={graphClassName}
      />
      <NodeDetailPanel
        node={selected}
        stats={selected ? analysis.nodeStats?.[selected.id] : undefined}
        findings={analysis.findings}
        className={panelClassName}
      />
    </div>
  );
}
