import { Link } from "react-router";

export function AiReadinessLine({ blocker, demoNote, showSettingsLink = true }: {
  blocker?: string;
  demoNote?: string;
  showSettingsLink?: boolean;
}) {
  if (blocker) {
    return (
      <span className="text-xs text-slate-500">
        {blocker}{" "}
        {showSettingsLink && <Link to="/app/settings" className="text-violet-300 hover:underline">Settings</Link>}
      </span>
    );
  }
  return demoNote ? <span className="text-[11px] text-slate-500">{demoNote}</span> : null;
}
