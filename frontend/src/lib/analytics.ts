/**
 * Anonymous usage counting for the public demo, with GoatCounter (https://www.goatcounter.com).
 *
 * Off unless VITE_GOATCOUNTER_CODE is set at build time, so self-hosted copies of DBLens never send
 * anything. When on, it counts page views and three events, and nothing else: no plan, SQL, names,
 * results or settings, and no cookies (GoatCounter counts unique visits with a short-lived hash).
 * GoatCounter's script also skips localhost, so local development isn't counted.
 */

export const EVENTS = {
  planAnalyzed: "plan-analyzed",
  plansCompared: "plans-compared",
  aiUsed: "ai-used",
} as const;
export type UsageEvent = (typeof EVENTS)[keyof typeof EVENTS];

const EVENT_TITLES: Record<UsageEvent, string> = {
  "plan-analyzed": "Plan analyzed",
  "plans-compared": "Plans compared",
  "ai-used": "AI feature used",
};

interface CountVars {
  path: string;
  title?: string;
  event?: boolean;
}
interface GoatCounter {
  no_onload?: boolean;
  count?: (vars: CountVars) => void;
}
declare global {
  interface Window {
    goatcounter?: GoatCounter;
  }
}

/** A GoatCounter site code: letters, digits and hyphens only, since it becomes part of a URL. */
export function validCode(code: string | undefined): string | undefined {
  const c = code?.trim().toLowerCase();
  return c && /^[a-z0-9-]{2,50}$/.test(c) ? c : undefined;
}

const CODE = validCode(import.meta.env.VITE_GOATCOUNTER_CODE);
export const analyticsEnabled = CODE !== undefined;

/** Counts made before GoatCounter's script has loaded, sent once it has. */
const pending: CountVars[] = [];

function send(vars: CountVars): void {
  if (!analyticsEnabled) return;
  const gc = typeof window !== "undefined" ? window.goatcounter : undefined;
  if (gc?.count) gc.count(vars);
  else pending.push(vars);
}

/** Loads GoatCounter's script. Called once at startup; does nothing when analytics is off. */
export function initAnalytics(): void {
  if (!analyticsEnabled || typeof document === "undefined" || window.goatcounter) return;
  window.goatcounter = { no_onload: true }; // page views are counted by route, see countPageView
  const script = document.createElement("script");
  script.async = true;
  script.src = "https://gc.zgo.at/count.js";
  script.dataset.goatcounter = `https://${CODE}.goatcounter.com/count`;
  script.onload = () => {
    while (pending.length > 0) {
      const vars = pending.shift();
      if (vars) window.goatcounter?.count?.(vars);
    }
  };
  document.head.appendChild(script);
}

/**
 * The path to count for a page: no query or hash, and a saved analysis's id replaced by ":id", so the
 * counts group by page and carry nothing specific to one person.
 */
export function normalizePath(pathname: string): string {
  const path = (pathname.split(/[?#]/)[0] ?? "").replace(/\/+$/, "") || "/";
  return path.replace(/^\/app\/plans\/[^/]+/, "/app/plans/:id");
}

export function countPageView(pathname: string): void {
  send({ path: normalizePath(pathname) });
}

export function countEvent(event: UsageEvent): void {
  send({ path: event, title: EVENT_TITLES[event], event: true });
}

/** Passes a successful result through unchanged, counting the event on the way. */
export function counted<T>(event: UsageEvent): (value: T) => T {
  return (value: T) => {
    countEvent(event);
    return value;
  };
}

/** GoatCounter's public counter for one path (enable "Allow adding visitor counts" in its settings). */
export function counterUrl(path: string): string | undefined {
  return CODE ? `https://${CODE}.goatcounter.com/counter/${encodeURIComponent(path)}.json` : undefined;
}

/** The number in a counter response: GoatCounter sends it as a string with thousands separators. */
export function parseCount(body: unknown): number | undefined {
  if (typeof body !== "object" || body === null) return undefined;
  const raw = (body as { count?: unknown }).count;
  if (typeof raw !== "string" && typeof raw !== "number") return undefined;
  const digits = String(raw).replace(/\D/g, "");
  return digits ? Number(digits) : undefined;
}

/** The public counter is shown only from this many plans on (VITE_USAGE_MIN_COUNT, default 500). */
export const USAGE_MIN_COUNT = (() => {
  const n = Number(import.meta.env.VITE_USAGE_MIN_COUNT);
  return Number.isFinite(n) && n >= 0 ? n : 500;
})();
