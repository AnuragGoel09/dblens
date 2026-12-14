import type { LucideIcon } from "lucide-react";

/**
 * An honest empty state for a feature that is planned but not built yet.
 * Shows what will appear here and which milestone delivers it; never fake data.
 */
export default function Placeholder({ icon: Icon, title, description, milestone, className = "" }: {
  icon: LucideIcon;
  title: string;
  description: string;
  milestone?: string;
  className?: string;
}) {
  return (
    <section className={`card flex flex-col items-center justify-center gap-2 p-8 text-center ${className}`}>
      <Icon className="h-6 w-6 text-slate-500" aria-hidden="true" />
      <h2 className="text-sm font-medium text-slate-200">{title}</h2>
      <p className="max-w-md text-sm text-slate-500">{description}</p>
      {milestone && (
        <span className="mt-1 rounded-full border border-accent-purple/30 bg-accent-purple/10 px-2.5 py-0.5 text-xs text-violet-300">
          {milestone}
        </span>
      )}
    </section>
  );
}
