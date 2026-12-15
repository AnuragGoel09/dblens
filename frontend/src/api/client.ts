/** Error shape returned by the backend (RFC 9457 Problem Details plus a stable `code`). */
export interface ApiProblem {
  type?: string;
  title?: string;
  status: number;
  detail?: string;
  code?: string;
  errors?: { field: string; message: string }[];
}

export class ApiError extends Error {
  readonly problem: ApiProblem;
  /** The parsed response body as sent, for endpoints whose error responses carry data. */
  readonly body: unknown;

  constructor(problem: ApiProblem, body?: unknown) {
    super(problem.detail ?? problem.title ?? `Request failed with status ${problem.status}`);
    this.name = "ApiError";
    this.problem = problem;
    this.body = body;
  }
}

/**
 * Where the API lives. Empty (same origin, e.g. behind nginx or the Vite dev proxy) unless the build sets
 * VITE_API_BASE_URL, as on hosts that serve the frontend and backend from different addresses.
 */
export const API_BASE = `${(import.meta.env.VITE_API_BASE_URL ?? "").replace(/\/+$/, "")}/api/v1`;

/**
 * Fetches JSON from the DBLens API. Non-2xx responses become {@link ApiError}; a body that is not
 * Problem Details still yields a usable error with the HTTP status.
 */
export async function apiFetch<T>(path: string, init?: RequestInit): Promise<T> {
  const response = await fetch(`${API_BASE}${path}`, {
    ...init,
    headers: { Accept: "application/json", ...init?.headers },
  });

  const text = await response.text();
  const body: unknown = text ? safeParse(text) : undefined;

  if (!response.ok) {
    const problem =
      body && typeof body === "object" ? (body as Partial<ApiProblem>) : ({} as Partial<ApiProblem>);
    throw new ApiError({ ...problem, status: response.status }, body);
  }
  return body as T;
}

/** Like {@link apiFetch} for endpoints that answer with text (e.g. Markdown reports). Errors are Problem Details. */
export async function apiFetchText(path: string, init?: RequestInit): Promise<string> {
  const response = await fetch(`${API_BASE}${path}`, {
    ...init,
    headers: { Accept: "text/markdown, application/problem+json", ...init?.headers },
  });
  const text = await response.text();
  if (!response.ok) {
    const body = text ? safeParse(text) : undefined;
    const problem = body && typeof body === "object" ? (body as Partial<ApiProblem>) : ({} as Partial<ApiProblem>);
    throw new ApiError({ ...problem, status: response.status }, body);
  }
  return text;
}

function safeParse(text: string): unknown {
  try {
    return JSON.parse(text);
  } catch {
    return undefined;
  }
}
