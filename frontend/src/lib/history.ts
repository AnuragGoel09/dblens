import type { AnalysisResponse, Severity } from "../api/plans";
import { describeNode, worst } from "./plan";

/**
 * Analysis history kept only in this browser (localStorage). Nothing is uploaded. Storage can be
 * unavailable or full (private browsing, quotas), so every access is guarded and failures degrade to
 * "no history" rather than breaking the app.
 */

const KEY = "dblens.history.v1";
export const MAX_ENTRIES = 20;
/** Stay well under typical 5 MB localStorage quotas. */
export const MAX_BYTES = 3_000_000;

export interface HistoryEntry {
  id: string;
  createdAt: string;
  title: string;
  executionTimeMs?: number;
  totalCost?: number;
  findingCount: number;
  worstSeverity?: Severity;
  analysis: AnalysisResponse;
  /** The plan as pasted, so AI explanations can be requested later (the server re-analyzes it). */
  planInput?: string;
}

export function loadHistory(): HistoryEntry[] {
  try {
    const raw = localStorage.getItem(KEY);
    if (!raw) return [];
    const parsed: unknown = JSON.parse(raw);
    return Array.isArray(parsed) ? parsed.filter(isEntry) : [];
  } catch {
    return [];
  }
}

export function getAnalysis(id: string): HistoryEntry | undefined {
  return loadHistory().find((e) => e.id === id);
}

/** Saves an analysis at the top of the history. Returns false if it could not be stored. */
export function saveAnalysis(analysis: AnalysisResponse, now: Date = new Date(), planInput?: string): boolean {
  const entry: HistoryEntry = {
    id: analysis.analysisId,
    createdAt: now.toISOString(),
    title: describeNode(analysis.plan),
    executionTimeMs: analysis.metrics.executionTimeMs,
    totalCost: analysis.metrics.totalCost,
    findingCount: analysis.findings.length,
    worstSeverity: worst(analysis.findings.map((f) => f.severity)),
    analysis,
    planInput,
  };
  let entries = [entry, ...loadHistory().filter((e) => e.id !== entry.id)].slice(0, MAX_ENTRIES);
  // Drop the oldest entries until the history fits; a single oversized analysis is not stored.
  while (entries.length > 0 && JSON.stringify(entries).length > MAX_BYTES) {
    entries = entries.slice(0, -1);
  }
  if (!entries.some((e) => e.id === entry.id)) return false;
  return write(entries);
}

export function deleteAnalysis(id: string): void {
  write(loadHistory().filter((e) => e.id !== id));
}

export function clearHistory(): void {
  try {
    localStorage.removeItem(KEY);
  } catch {
    // Storage unavailable: nothing to clear.
  }
}

function write(entries: HistoryEntry[]): boolean {
  try {
    localStorage.setItem(KEY, JSON.stringify(entries));
    return true;
  } catch {
    return false;
  }
}

function isEntry(value: unknown): value is HistoryEntry {
  if (typeof value !== "object" || value === null) return false;
  const v = value as Partial<HistoryEntry>;
  return typeof v.id === "string" && typeof v.createdAt === "string" && typeof v.analysis === "object" && v.analysis !== null;
}
