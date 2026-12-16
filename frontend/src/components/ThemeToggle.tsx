import { Monitor, Moon, Sun } from "lucide-react";
import { setThemePreference, useThemePreference, type ThemePreference } from "../lib/theme";

const NEXT: Record<ThemePreference, ThemePreference> = { system: "light", light: "dark", dark: "system" };
const LABEL: Record<ThemePreference, string> = { system: "System theme", light: "Light theme", dark: "Dark theme" };
const ICON = { system: Monitor, light: Sun, dark: Moon };

/** Cycles system → light → dark. The icon shows the current choice. */
export default function ThemeToggle({ className = "" }: { className?: string }) {
  const pref = useThemePreference();
  const Icon = ICON[pref];
  return (
    <button
      type="button"
      onClick={() => setThemePreference(NEXT[pref])}
      className={`inline-flex items-center gap-2 rounded-lg p-2 text-sm text-fg-3 transition hover:bg-subtle hover:text-fg ${className}`}
      aria-label={`${LABEL[pref]}. Switch to ${LABEL[NEXT[pref]].toLowerCase()}`}
      title={`${LABEL[pref]} (click to change)`}
    >
      <Icon className="h-4 w-4" aria-hidden="true" />
    </button>
  );
}
