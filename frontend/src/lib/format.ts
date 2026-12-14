/** Formatting helpers. Each returns undefined for a missing value so callers show "not available". */

export function formatMs(ms: number | undefined): string | undefined {
  if (ms === undefined) return undefined;
  if (ms < 1) return `${ms.toFixed(3)} ms`;
  if (ms < 1000) return `${ms.toFixed(ms < 10 ? 2 : 1)} ms`;
  return `${(ms / 1000).toFixed(2)} s`;
}

export function formatNumber(n: number | undefined, maxFractionDigits = 2): string | undefined {
  if (n === undefined) return undefined;
  return n.toLocaleString("en-US", { maximumFractionDigits: maxFractionDigits });
}

/** Rows across all loops (PostgreSQL reports rows per loop). */
export function totalRows(rows: number | undefined, loops: number | undefined): number | undefined {
  return rows === undefined || loops === undefined ? undefined : rows * loops;
}
