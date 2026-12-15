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
