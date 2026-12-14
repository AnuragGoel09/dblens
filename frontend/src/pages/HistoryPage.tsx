import { useState } from "react";
import { Link } from "react-router";
import { Check, History, Pencil, Trash2, X } from "lucide-react";
import PageHeader from "../components/PageHeader";
import Placeholder from "../components/Placeholder";
import SeverityBadge from "../components/SeverityBadge";
import { clearHistory, deleteAnalysis, displayName, loadHistory, renameAnalysis, type HistoryEntry } from "../lib/history";
import { autoName, MAX_NAME_LENGTH } from "../lib/planName";

export default function HistoryPage() {
  const [entries, setEntries] = useState<HistoryEntry[]>(() => loadHistory());
  const [editing, setEditing] = useState<{ id: string; value: string }>();

  const saveName = () => {
    if (!editing) return;
    renameAnalysis(editing.id, editing.value);
    setEditing(undefined);
    setEntries(loadHistory());
  };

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
          {entries.map((e) => {
            const title = displayName(e);
            return (
              <li key={e.id} className="card flex items-center gap-3 p-3">
                {editing?.id === e.id ? (
                  <form className="flex min-w-0 flex-1 items-center gap-2" onSubmit={(ev) => { ev.preventDefault(); saveName(); }}>
                    <input
                      autoFocus
                      type="text"
                      value={editing.value}
                      maxLength={MAX_NAME_LENGTH}
                      onChange={(ev) => setEditing({ id: e.id, value: ev.target.value })}
                      onKeyDown={(ev) => ev.key === "Escape" && setEditing(undefined)}
                      placeholder={autoName(e.analysis)}
                      aria-label="New name"
                      className="input flex-1"
                    />
                    <button type="submit" className="rounded-lg p-2 text-emerald-300 hover:bg-white/5" aria-label="Save name">
                      <Check className="h-4 w-4" />
                    </button>
                    <button type="button" className="rounded-lg p-2 text-slate-500 hover:bg-white/5" aria-label="Cancel renaming"
                      onClick={() => setEditing(undefined)}>
                      <X className="h-4 w-4" />
                    </button>
                  </form>
                ) : (
                  <Link to={`/app/plans/${e.id}`} className="min-w-0 flex-1 hover:text-white">
                    <p className="truncate text-sm font-medium text-slate-100">{title}</p>
                    <p className="truncate text-xs text-slate-500">
                      {new Date(e.createdAt).toLocaleString()}
                      {e.name && ` · ${autoName(e.analysis)}`}
                      {` · ${e.findingCount} finding${e.findingCount === 1 ? "" : "s"}`}
                    </p>
                  </Link>
                )}
                {e.worstSeverity && <SeverityBadge severity={e.worstSeverity} />}
                {editing?.id !== e.id && (
                  <button
                    type="button"
                    className="rounded-lg p-2 text-slate-500 hover:bg-white/5 hover:text-slate-200"
                    onClick={() => setEditing({ id: e.id, value: e.name ?? "" })}
                    aria-label={`Rename analysis ${title}`}
                  >
                    <Pencil className="h-4 w-4" />
                  </button>
                )}
                <button
                  type="button"
                  className="rounded-lg p-2 text-slate-500 hover:bg-white/5 hover:text-rose-300"
                  onClick={() => remove(e.id)}
                  aria-label={`Delete analysis ${title}`}
                >
                  <Trash2 className="h-4 w-4" />
                </button>
              </li>
            );
          })}
        </ul>
      )}
    </>
  );
}
