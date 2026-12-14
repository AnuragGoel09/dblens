import type { Severity } from "../api/plans";

const STYLES: Record<Severity, string> = {
  CRITICAL: "border-rose-400/40 bg-rose-500/15 text-rose-200",
  WARNING: "border-amber-400/40 bg-amber-400/10 text-amber-200",
  INFO: "border-sky-400/30 bg-sky-400/10 text-sky-200",
};

const LABELS: Record<Severity, string> = { CRITICAL: "Critical", WARNING: "Warning", INFO: "Info" };

export default function SeverityBadge({ severity }: { severity: Severity }) {
  return (
    <span className={`inline-flex shrink-0 items-center rounded-full border px-2 py-0.5 text-[11px] font-medium ${STYLES[severity]}`}>
      {LABELS[severity]}
    </span>
  );
}

const ORDER: Severity[] = ["INFO", "WARNING", "CRITICAL"];

/** The most severe of several severities, or undefined for none. */
export function worst(severities: Severity[]): Severity | undefined {
  return severities.reduce<Severity | undefined>(
    (acc, s) => (acc === undefined || ORDER.indexOf(s) > ORDER.indexOf(acc) ? s : acc),
    undefined,
  );
}
