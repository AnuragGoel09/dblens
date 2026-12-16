import type { LucideIcon } from "lucide-react";

interface MetricCardProps {
  label: string;
  icon: LucideIcon;
  /** Formatted value, or undefined when the metric is not available. Never pass a placeholder number. */
  value?: string;
  hint?: string;
}

export default function MetricCard({ label, icon: Icon, value, hint }: MetricCardProps) {
  return (
    <div className="card p-4">
      <div className="flex items-center justify-between text-xs font-medium uppercase tracking-wide text-fg-3">
        {label}
        <Icon className="h-4 w-4 text-accent-text" aria-hidden="true" />
      </div>
      <div className="mt-3 text-2xl font-semibold text-fg" aria-label={`${label} value`}>
        {value ?? <span className="text-fg-4">—</span>}
      </div>
      <p className="mt-1 text-xs text-fg-4">{value === undefined ? "Not available" : hint}</p>
    </div>
  );
}
