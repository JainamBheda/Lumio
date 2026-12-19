import {
  mapProblemToFormErrors,
  type ProblemViolation,
} from "./auth-validation.ts";

const DEFAULT_BASE_URL = "http://localhost:8080";
const CSRF_COOKIE_NAME = "XSRF-TOKEN";

export type Session = {
  authenticated: true;
  email: string;
  admin?: boolean;
};

export type MessageResponse = {
  message: string;
};

/** Identity providers a candidate can sign in with. */
export type OidcProvider = "google" | "linkedin";

export type StatusResponse<T extends string> = {
  status: T;
};

type JsonObject = Record<string, unknown>;

export class AuthApiError extends Error {
  readonly status: number;
  readonly code: string;
  readonly detail?: string;
  readonly violations: ProblemViolation[];

  constructor(
    message: string,
    status: number,
    code: string,
    detail?: string,
    violations: ProblemViolation[] = [],
  ) {
    super(message);
    this.name = "AuthApiError";
    this.status = status;
    this.code = code;
    this.detail = detail;
    this.violations = violations;
  }
}

let csrfTokenPromise: Promise<string> | null = null;

function isJsonObject(value: unknown): value is JsonObject {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

/** Base URL shared by auth API calls and the browser-side OAuth entry point. */
export function apiBaseUrl(): string {
  return (process.env.NEXT_PUBLIC_API_BASE_URL ?? DEFAULT_BASE_URL).replace(
    /\/+$/,
    "",
  );
}

function endpoint(path: string): string {
  return `${apiBaseUrl()}/api/v1/auth${path}`;
}

/**
 * Browser entry point for Spring Security's authorization-code flow with a provider.
 * This is a full-page navigation, never a fetch call with credentials.
 */
export function oidcAuthorizationUrl(provider: OidcProvider): string {
  return `${apiBaseUrl()}/oauth2/authorization/${provider}`;
}

function readCsrfCookie(): string | undefined {
  if (typeof document === "undefined") {
    return undefined;
  }
  const prefix = `${CSRF_COOKIE_NAME}=`;
  const entry = document.cookie
    .split(";")
    .map((part) => part.trim())
    .find((part) => part.startsWith(prefix));
  if (!entry) {
    return undefined;
  }
  const value = entry.slice(prefix.length);
  try {
    return decodeURIComponent(value);
  } catch {
    return value;
  }
}

async function toAuthApiError(response: Response): Promise<AuthApiError> {
  let payload: unknown = null;
  try {
    payload = await response.json();
  } catch {
    payload = null;
  }

  const problem = isJsonObject(payload) ? payload : {};
  const code =
    typeof problem.code === "string" && problem.code.trim().length > 0
      ? problem.code
      : "REQUEST_FAILED";
  const detail = typeof problem.detail === "string" ? problem.detail : undefined;
  const violations = Array.isArray(problem.violations)
    ? problem.violations.filter(isJsonObject)
    : [];

  const { message } = mapProblemToFormErrors({
    code,
    detail,
    violations,
  });

  return new AuthApiError(
    message,
    response.status,
    code,
    detail,
    violations as ProblemViolation[],
  );
}

async function fetchCsrfToken(): Promise<string> {
  const response = await fetch(endpoint("/csrf"), {
    credentials: "include",
    cache: "no-store",
  });

  if (!response.ok) {
    const cookieToken = readCsrfCookie();
    if (cookieToken) {
      return cookieToken;
    }
    throw await toAuthApiError(response);
  }

  let payload: unknown = null;
  try {
    payload = await response.json();
  } catch {
    payload = null;
  }

  const token =
    isJsonObject(payload) && typeof payload.token === "string"
      ? payload.token
      : readCsrfCookie();

  if (!token) {
    throw new AuthApiError(
      "Your session expired. Please refresh the page and try again.",
      response.status,
      "CSRF_UNAVAILABLE",
    );
  }

  return token;
}

/** Fetches the CSRF token once per browser session and caches the promise. */
export function getCsrfToken(): Promise<string> {
  if (csrfTokenPromise) {
    return csrfTokenPromise;
  }

  // Never share cached browser state across server requests.
  if (typeof window === "undefined") {
    return fetchCsrfToken();
  }

  csrfTokenPromise = fetchCsrfToken().catch((error: unknown) => {
    csrfTokenPromise = null;
    throw error;
  });
  return csrfTokenPromise;
}

export function clearCsrfTokenCache(): void {
  csrfTokenPromise = null;
}

async function request<T>(path: string, init: RequestInit): Promise<T> {
  const response = await fetch(endpoint(path), {
    ...init,
    credentials: "include",
    cache: "no-store",
  });

  if (!response.ok) {
    throw await toAuthApiError(response);
  }

  if (response.status === 204) {
    return undefined as T;
  }

  let payload: unknown = null;
  try {
    payload = await response.json();
  } catch {
    payload = null;
  }
  return payload as T;
}

async function post<T>(
  path: string,
  body?: Record<string, string>,
  allowCsrfRetry = true,
): Promise<T> {
  let token: string;
  try {
    token = await getCsrfToken();
  } catch (error) {
    if (error instanceof AuthApiError) {
      throw error;
    }
    throw new AuthApiError(
      "Your session expired. Please refresh the page and try again.",
      0,
      "CSRF_UNAVAILABLE",
    );
  }

  try {
    return await request<T>(path, {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        "X-CSRF-Token": token,
      },
      body: body === undefined ? undefined : JSON.stringify(body),
    });
  } catch (error) {
    const isCsrfFailure =
      error instanceof AuthApiError &&
      (error.status === 403 ||
        error.code === "CSRF_MISMATCH" ||
        error.code === "INVALID_CSRF" ||
        error.code === "CSRF_UNAVAILABLE");
    if (isCsrfFailure && allowCsrfRetry) {
      clearCsrfTokenCache();
      return post<T>(path, body, false);
    }
    throw error;
  }
}

export function register(
  email: string,
  password: string,
): Promise<StatusResponse<"authenticated">> {
  return post<StatusResponse<"authenticated">>("/register", { email, password });
}

export function login(
  email: string,
  password: string,
): Promise<StatusResponse<"authenticated">> {
  return post<StatusResponse<"authenticated">>("/login", { email, password });
}

export function logout(): Promise<void> {
  return post<void>("/logout");
}

export function getSession(): Promise<Session> {
  return request<Session>("/me", { method: "GET" });
}

let sessionInFlight: Promise<Session> | null = null;

/**
 * The current session, with one request shared by everything that asks while it is in flight: the top bar and
 * the sidebar both ask on each page load. Nothing is kept once it settles, so a later sign-in never reads an
 * earlier account's answer.
 */
export function sharedSession(load: () => Promise<Session> = getSession): Promise<Session> {
  if (sessionInFlight) return sessionInFlight;
  const pending = load().finally(() => {
    if (sessionInFlight === pending) sessionInFlight = null;
  });
  sessionInFlight = pending;
  return pending;
}

export function requestPasswordReset(email: string): Promise<MessageResponse> {
  return post<MessageResponse>("/password-reset/request", { email });
}

export function confirmPasswordReset(
  token: string,
  password: string,
): Promise<StatusResponse<"password-updated">> {
  return post<StatusResponse<"password-updated">>("/password-reset/confirm", {
    token,
    password,
  });
}

/**
 * Verifies the current password and arms the server-side link request. The
 * password is only sent in the JSON body over the existing CSRF-protected
 * `post` path; it is never placed in a URL or passed to the OAuth redirect.
 */
export function startOidcLink(
  provider: OidcProvider,
  password: string,
): Promise<MessageResponse> {
  return post<MessageResponse>(`/${provider}/link/start`, { password });
}
