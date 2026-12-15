import { Link, useParams } from "react-router";
import { ArrowLeft, SearchX } from "lucide-react";
import PageHeader from "../components/PageHeader";
import AiWorkbench from "../components/AiWorkbench";
import ExportBar from "../components/ExportBar";
import { analysisReport } from "../api/report";
import { fileBase } from "../lib/download";
import PlanExplorer from "../components/PlanExplorer";
import FindingsPanel from "../components/FindingsPanel";
import RecommendationsPanel from "../components/RecommendationsPanel";
import { displayName, getAnalysis } from "../lib/history";
import { allNodes, describeNode } from "../lib/plan";
import { formatMs, formatNumber } from "../lib/format";

/** Full-size plan explorer for an analysis kept in this browser's history. */
export default function PlanDetailsPage() {
  const { analysisId = "" } = useParams();
  const entry = getAnalysis(analysisId);

  if (!entry) {
    return (
      <>
        <PageHeader title="Execution Plan Details" />
        <div className="card flex flex-col items-center gap-3 p-10 text-center text-sm text-slate-400">
          <SearchX className="h-6 w-6 text-slate-500" aria-hidden="true" />
          <p>This analysis isn't in this browser's history. History is stored only on the device where you ran it.</p>
          <Link to="/app/analyze" className="btn-secondary">Analyze a plan</Link>
        </div>
      </>
    );
  }

  const { analysis } = entry;
  const m = analysis.metrics;
  const summary = [
    m.executionTimeMs !== undefined && `execution ${formatMs(m.executionTimeMs)}`,
    m.totalCost !== undefined && `cost ${formatNumber(m.totalCost)}`,
    m.actualRows !== undefined && `${formatNumber(m.actualRows)} rows`,
    `${analysis.summary.nodeCount} operations`,
    `analyzed ${new Date(entry.createdAt).toLocaleString()}`,
  ].filter(Boolean).join(" · ");

  return (
    <>
      <PageHeader
        title={displayName(entry)}
        description={summary}
        actions={
          <Link to="/app/history" className="btn-secondary">
            <ArrowLeft className="h-4 w-4" aria-hidden="true" /> History
          </Link>
        }
      />
      <ExportBar
        className="mb-4"
        getMarkdown={(anonymize) => analysisReport(entry.planInput ?? "", { title: displayName(entry), anonymize })}
        jsonData={{ kind: "analysis", name: displayName(entry), savedAt: entry.createdAt, analysis }}
        fileBase={fileBase(displayName(entry), "analysis")}
        unavailableReason={entry.planInput ? undefined : "The original plan text wasn't saved with this older analysis, so a Markdown report can't be made. Analyze it again, or download JSON."}
      />
      <PlanExplorer
        analysis={analysis}
        planInput={entry.planInput}
        graphClassName="h-[calc(100vh-14rem)] min-h-[420px]"
        panelClassName="max-h-[calc(100vh-14rem)]"
      />
      <div className="mt-6 grid items-start gap-4 lg:grid-cols-2">
        <FindingsPanel
          findings={analysis.findings}
          nodeLabels={Object.fromEntries(allNodes(analysis.plan).map((n) => [n.id, describeNode(n)]))}
          planInput={entry.planInput}
        />
        <RecommendationsPanel recommendations={analysis.recommendations} planInput={entry.planInput} />
      </div>
      <AiWorkbench analysis={analysis} planInput={entry.planInput} />
    </>
  );
}
