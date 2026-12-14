import { useState } from "react";
import { Link } from "react-router";
import { History, Trash2 } from "lucide-react";
import PageHeader from "../components/PageHeader";
import Placeholder from "../components/Placeholder";
import SeverityBadge from "../components/SeverityBadge";
import { clearHistory, deleteAnalysis, loadHistory, type HistoryEntry } from "../lib/history";
import { formatMs, formatNumber } from "../lib/format";

export default function HistoryPage() {
  const [entries, setEntries] = useState<HistoryEntry[]>(() => loadHistory());

  const remove = (id: string) => {
    deleteAnalysis(id);
    setEntries(loadHistory());
  };

  const clearAll = () => {
    clearHistory();
    setEntries([]);
  };

  return (
    <>
      <PageHeader
        title="Plan History"
        description="Your recent analyses. Stored only in this browser and never uploaded. Execution plans can reveal table and column names, so clear it on shared computers."
        actions={
          entries.length > 0 && (
            <button type="button" className="btn-secondary" onClick={clearAll}>
              <Trash2 className="h-4 w-4" aria-hidden="true" /> Clear all
            </button>
          )
        }
      />
      {entries.length === 0 ? (
        <Placeholder
          className="min-h-80"
          icon={History}
          title="No analyses yet"
          description="Analyses you run appear here so you can reopen them. The last 20 are kept in this browser."
        />
      ) : (
        <ul className="space-y-2" aria-label="Saved analyses">
          {entries.map((e) => (
            <li key={e.id} className="card flex items-center gap-3 p-3">
              <Link to={`/app/plans/${e.id}`} className="min-w-0 flex-1 hover:text-white">
                <p className="truncate text-sm font-medium text-slate-100">{e.title}</p>
                <p className="text-xs text-slate-500">
                  {new Date(e.createdAt).toLocaleString()}
                  {e.executionTimeMs !== undefined && ` · ${formatMs(e.executionTimeMs)}`}
                  {e.executionTimeMs === undefined && e.totalCost !== undefined && ` · cost ${formatNumber(e.totalCost)}`}
                  {` · ${e.findingCount} finding${e.findingCount === 1 ? "" : "s"}`}
                </p>
              </Link>
              {e.worstSeverity && <SeverityBadge severity={e.worstSeverity} />}
              <button
                type="button"
                className="rounded-lg p-2 text-slate-500 hover:bg-white/5 hover:text-rose-300"
                onClick={() => remove(e.id)}
                aria-label={`Delete analysis ${e.title}`}
              >
                <Trash2 className="h-4 w-4" />
              </button>
            </li>
          ))}
        </ul>
      )}
    </>
  );
}
