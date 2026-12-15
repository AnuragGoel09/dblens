import { apiFetchText } from "./client";

export interface ReportOptions {
  /** Heading for the report, e.g. the analysis's name. */
  title?: string;
  /** Replace table, column and index names and literal values with placeholders. */
  anonymize?: boolean;
}

function post(path: string, body: unknown): Promise<string> {
  return apiFetchText(path, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify(body),
  });
}

/** The analysis of a plan as a Markdown report (for a pull request, issue or ticket). Nothing is stored. */
export function analysisReport(planInput: string, options: ReportOptions = {}): Promise<string> {
  return post("/plans/report", { plan: planInput, title: options.title || undefined, anonymize: options.anonymize ?? false });
}

/** A before/after comparison as a Markdown report. */
export function comparisonReport(before: string, after: string, options: ReportOptions = {}): Promise<string> {
  return post("/plans/compare/report", { before, after, title: options.title || undefined, anonymize: options.anonymize ?? false });
}
