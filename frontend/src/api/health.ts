import { useQuery } from "@tanstack/react-query";
import { ApiError, apiFetch } from "./client";

/** DISABLED: the server runs without a database, which nothing in DBLens needs today. */
export type Status = "UP" | "DOWN" | "DISABLED";

export interface HealthReport {
  status: Status;
  version: string;
  database: { status: Status };
}

/**
 * The health endpoint answers 503 with a full report when the database is down, so a 503 is
 * still a valid report rather than a failure.
 */
export async function fetchHealth(): Promise<HealthReport> {
  try {
    return await apiFetch<HealthReport>("/health");
  } catch (e) {
    if (e instanceof ApiError && e.problem.status === 503 && isHealthReport(e.body)) {
      return e.body;
    }
    throw e;
  }
}

function isHealthReport(value: unknown): value is HealthReport {
  return (
    typeof value === "object" &&
    value !== null &&
    "status" in value &&
    "database" in value
  );
}

export function useHealth() {
  return useQuery({
    queryKey: ["health"],
    queryFn: fetchHealth,
    refetchInterval: 30_000,
  });
}
