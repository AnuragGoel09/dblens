import type { Severity } from "../api/plans";

const STYLES: Record<Severity, string> = {
  CRITICAL: "border-crit/40 bg-crit/15 text-crit-text",
  WARNING: "border-warn/40 bg-warn/10 text-warn-text",
  INFO: "border-info/30 bg-info/10 text-info-text",
};

const LABELS: Record<Severity, string> = { CRITICAL: "Critical", WARNING: "Warning", INFO: "Info" };

export default function SeverityBadge({ severity }: { severity: Severity }) {
  return (
    <span className={`inline-flex shrink-0 items-center rounded-full border px-2 py-0.5 text-[11px] font-medium ${STYLES[severity]}`}>
      {LABELS[severity]}
    </span>
  );
}
