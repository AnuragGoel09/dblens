export type JsonCheck = { kind: "empty" } | { kind: "valid" } | { kind: "invalid"; message: string };

/** Client-side check only: is this JSON at all? Real plan validation happens on the server (PR 2). */
export function checkJson(text: string): JsonCheck {
  if (!text.trim()) return { kind: "empty" };
  try {
    JSON.parse(text);
    return { kind: "valid" };
  } catch (e) {
    return { kind: "invalid", message: e instanceof Error ? e.message : "Invalid JSON" };
  }
}
