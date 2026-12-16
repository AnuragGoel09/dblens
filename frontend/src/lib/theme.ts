/**
 * Light or dark theme. The preference ("system", "light" or "dark") is remembered in localStorage; the
 * applied theme is the data-theme attribute on <html>, which index.css reads. index.html sets it before
 * the first paint with the same rule as resolveTheme, so the page never flashes the wrong colours.
 */
import { useSyncExternalStore } from "react";

export type ThemePreference = "system" | "light" | "dark";
export type Theme = "light" | "dark";

export const THEME_KEY = "dblens.theme";
const DARK_QUERY = "(prefers-color-scheme: dark)";
const listeners = new Set<() => void>();

export function getThemePreference(): ThemePreference {
  try {
    const v = localStorage.getItem(THEME_KEY);
    return v === "light" || v === "dark" ? v : "system";
  } catch {
    return "system";
  }
}

export function resolveTheme(pref: ThemePreference): Theme {
  if (pref !== "system") return pref;
  return typeof window !== "undefined" && window.matchMedia?.(DARK_QUERY).matches ? "dark" : "light";
}

export function setThemePreference(pref: ThemePreference): void {
  try {
    if (pref === "system") localStorage.removeItem(THEME_KEY);
    else localStorage.setItem(THEME_KEY, pref);
  } catch {
    // Storage unavailable: the choice still applies for this page.
  }
  applyTheme(pref);
}

export function applyTheme(pref: ThemePreference = getThemePreference()): void {
  document.documentElement.dataset.theme = resolveTheme(pref);
  listeners.forEach((l) => l());
}

function subscribe(listener: () => void): () => void {
  listeners.add(listener);
  const mq = window.matchMedia?.(DARK_QUERY);
  const onSystemChange = () => {
    if (getThemePreference() === "system") applyTheme("system");
  };
  mq?.addEventListener?.("change", onSystemChange);
  return () => {
    listeners.delete(listener);
    mq?.removeEventListener?.("change", onSystemChange);
  };
}

function currentTheme(): Theme {
  return document.documentElement.dataset.theme === "dark" ? "dark" : "light";
}

/** The theme in effect now; re-renders when it changes. */
export function useTheme(): Theme {
  return useSyncExternalStore(subscribe, currentTheme, () => "light");
}

/** The remembered preference; re-renders when it changes. */
export function useThemePreference(): ThemePreference {
  return useSyncExternalStore(subscribe, getThemePreference, () => "system");
}

/** A colour token's current value, e.g. themeColor("--c-crit"), for code that can't use CSS classes. */
export function themeColor(name: string): string {
  return getComputedStyle(document.documentElement).getPropertyValue(name).trim();
}
