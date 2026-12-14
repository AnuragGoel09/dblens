import type { AnalysisResponse } from "../api/plans";
import { allNodes, describeNode } from "./plan";
import { formatMs, formatNumber } from "./format";

/** Longest name a user can give an analysis. */
export const MAX_NAME_LENGTH = 120;
const MAX_TABLES = 3;

/**
 * A readable default name from the plan itself: the top operation, the tables it reads and the execution
 * time (or the planner cost when the plan has no timings), e.g. "Hash Join · orders, customers · 13.0 ms".
 */
export function autoName(analysis: AnalysisResponse): string {
  const root = analysis.plan;
  const tables = [...new Set(allNodes(root).map((n) => n.relationName).filter((t): t is string => Boolean(t)))];
  const parts: string[] = [];
  if (root.relationName && tables.length === 1) {
    parts.push(describeNode(root)); // "Seq Scan on orders" already names the only table
  } else {
    parts.push(root.nodeType);
    if (tables.length > 0) {
      const shown = tables.slice(0, MAX_TABLES).join(", ");
      parts.push(tables.length > MAX_TABLES ? `${shown} +${tables.length - MAX_TABLES} more` : shown);
    }
  }
  const { executionTimeMs, totalCost } = analysis.metrics;
  if (executionTimeMs !== undefined && executionTimeMs !== null) parts.push(formatMs(executionTimeMs) ?? "");
  else if (totalCost !== undefined && totalCost !== null) parts.push(`cost ${formatNumber(totalCost)}`);
  return parts.filter(Boolean).join(" · ");
}

/** Trims a user-given name and caps its length; empty means "no name". */
export function cleanName(name: string | undefined): string | undefined {
  const trimmed = name?.replace(/\s+/g, " ").trim();
  if (!trimmed) return undefined;
  return trimmed.length > MAX_NAME_LENGTH ? trimmed.slice(0, MAX_NAME_LENGTH) : trimmed;
}
