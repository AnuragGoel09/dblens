import { Link } from "react-router";
import { useAiStatus } from "../api/ai";
import { getApiKey, loadAiSettings, missingSetup } from "../lib/aiSettings";

/**
 * What stops an AI request right now (missing plan text, key or model), or undefined if ready, plus a
 * line about the free demo's remaining allowance.
 */
export function useAiReadiness(planInput: string | undefined) {
  const status = useAiStatus();
  const settings = loadAiSettings();
  const blocker = !planInput
    ? "The original plan text isn't available for this analysis. Analyze it again to use AI."
    : missingSetup(settings, getApiKey(), status.data?.demoAvailable ?? false);
  const demoNote = !blocker && settings.mode === "demo" && status.data?.demoAvailable
    ? `Free demo: ${status.data.demoRemainingToday} of ${status.data.demoDailyLimit} AI requests left today`
    : undefined;
  return { blocker, demoNote, settings };
}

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
