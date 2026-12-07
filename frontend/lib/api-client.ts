import { apiBaseUrl, getCsrfToken } from "./auth-api.ts";

/** A failed API call: the client-safe message, plus the HTTP status and problem code to branch on. */
export class ApiError extends Error {
  readonly status: number;
  readonly code: string | null;
  readonly fields: string[];

  constructor(message: string, status: number, code: string | null = null, fields: string[] = []) {
    super(message);
    this.name = "ApiError";
    this.status = status;
    this.code = code;
    this.fields = fields;
  }
}

type Problem = { detail?: string; code?: string; violations?: { field?: string }[] };

/**
 * Calls the backend with the session cookie, never caches, and sends the CSRF token on every
 * request that can change state, with or without a body.
 */
export async function api<T>(path: string, init: RequestInit = {}): Promise<T> {
  const headers = new Headers(init.headers);
  if (init.body !== undefined) headers.set("Content-Type", "application/json");
  if (init.method && !["GET", "HEAD"].includes(init.method.toUpperCase())) headers.set("X-CSRF-TOKEN", await getCsrfToken());
  const response = await fetch(`${apiBaseUrl()}/api/v1${path}`, { ...init, headers, credentials: "include", cache: "no-store" });
  if (!response.ok) {
    const payload = await response.json().catch(() => ({})) as Problem;
    const message = response.status === 401 ? "Sign in to continue." : payload.detail ?? "The request could not be completed.";
    const fields = (payload.violations ?? []).map((violation) => violation.field ?? "").filter(Boolean);
    throw new ApiError(message, response.status, payload.code ?? null, fields);
  }
  if (response.status === 204) return undefined as T;
  // Some successes carry no body (202 Accepted, for example).
  const text = await response.text();
  return (text ? JSON.parse(text) : undefined) as T;
}
