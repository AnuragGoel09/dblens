import { useState } from "react";
import { Check, ClipboardCopy, Download, FileJson, Loader2 } from "lucide-react";
import { ApiError } from "../api/client";
import { downloadText } from "../lib/download";

type Busy = "copy" | "md" | undefined;

/**
 * Export an analysis or comparison: copy or download a Markdown report (rendered by the backend, with an
 * option to hide names for sharing publicly), or download the full result as JSON.
 */
export default function ExportBar({ getMarkdown, jsonData, fileBase, unavailableReason, className = "" }: {
  getMarkdown: (anonymize: boolean) => Promise<string>;
  /** The full result, saved as-is (with real names). */
  jsonData: unknown;
  fileBase: string;
  /** Why the Markdown report can't be made (e.g. the plan text isn't available); JSON still works. */
  unavailableReason?: string;
  className?: string;
}) {
  const [anonymize, setAnonymize] = useState(false);
  const [busy, setBusy] = useState<Busy>();
  const [status, setStatus] = useState<{ ok: boolean; text: string }>();

  const markdown = async (action: "copy" | "md") => {
    setBusy(action);
    setStatus(undefined);
    let md: string;
    try {
      md = await getMarkdown(anonymize);
    } catch (e) {
      const problem = e instanceof ApiError ? e.problem : undefined;
      setStatus({ ok: false, text: problem ? `${problem.title ?? "Export failed"}: ${(e as Error).message}` : "Could not reach the DBLens API." });
      setBusy(undefined);
      return;
    }
    if (action === "copy") {
      try {
        await navigator.clipboard.writeText(md);
        setStatus({ ok: true, text: "Markdown copied. Paste it into a pull request, issue or ticket." });
      } catch {
        setStatus({ ok: false, text: "Your browser didn't allow copying. Use Download .md instead." });
      }
    } else {
      downloadText(`${fileBase}${anonymize ? "-anonymized" : ""}.md`, md, "text/markdown");
      setStatus({ ok: true, text: "Markdown report downloaded." });
    }
    setBusy(undefined);
  };

  const json = () => {
    const payload = { exportedBy: "DBLens", exportedAt: new Date().toISOString(), ...(jsonData as object) };
    downloadText(`${fileBase}.json`, `${JSON.stringify(payload, null, 2)}\n`, "application/json");
    setStatus({ ok: true, text: "JSON downloaded (includes real names)." });
  };

  const mdDisabled = Boolean(unavailableReason) || busy !== undefined;

  return (
    <div className={`card flex flex-wrap items-center gap-x-3 gap-y-2 p-3 ${className}`} role="group" aria-label="Export">
      <span className="text-xs font-medium uppercase tracking-wide text-slate-500">Export</span>
      <button type="button" className="btn-secondary" onClick={() => void markdown("copy")} disabled={mdDisabled} title={unavailableReason}>
        {busy === "copy" ? <Loader2 className="h-3.5 w-3.5 animate-spin" aria-hidden="true" /> : <ClipboardCopy className="h-3.5 w-3.5" aria-hidden="true" />}
        Copy Markdown
      </button>
      <button type="button" className="btn-secondary" onClick={() => void markdown("md")} disabled={mdDisabled} title={unavailableReason}>
        {busy === "md" ? <Loader2 className="h-3.5 w-3.5 animate-spin" aria-hidden="true" /> : <Download className="h-3.5 w-3.5" aria-hidden="true" />}
        Download .md
      </button>
      <button type="button" className="btn-secondary" onClick={json}>
        <FileJson className="h-3.5 w-3.5" aria-hidden="true" /> Download JSON
      </button>
      <label className="flex items-center gap-2 text-xs text-slate-400">
        <input type="checkbox" checked={anonymize} onChange={(e) => setAnonymize(e.target.checked)} disabled={Boolean(unavailableReason)} />
        Hide table, column and index names (Markdown)
      </label>
      <p className={`w-full text-xs ${status?.ok === false ? "text-rose-300" : "text-slate-500"}`} aria-live="polite">
        {status ? (
          <span className="inline-flex items-center gap-1">
            {status.ok && <Check className="h-3 w-3 text-emerald-400" aria-hidden="true" />}
            {status.text}
          </span>
        ) : unavailableReason ?? ""}
      </p>
    </div>
  );
}
