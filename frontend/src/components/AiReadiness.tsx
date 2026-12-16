import { Link } from "react-router";

export function AiReadinessLine({ blocker, demoNote, showSettingsLink = true }: {
  blocker?: string;
  demoNote?: string;
  showSettingsLink?: boolean;
}) {
  if (blocker) {
    return (
      <span className="text-xs text-fg-4">
        {blocker}{" "}
        {showSettingsLink && <Link to="/app/settings" className="text-accent-text hover:underline">Settings</Link>}
      </span>
    );
  }
  return demoNote ? <span className="text-[11px] text-fg-4">{demoNote}</span> : null;
}
