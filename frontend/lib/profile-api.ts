const DEFAULT_BASE_URL = "http://localhost:8080";
const CSRF_COOKIE_NAME = "XSRF-TOKEN";

export type CandidateProfile = {
  fullName: string | null;
  graduationYear: number | null;
  degree: string | null;
  fieldOfStudy: string | null;
  institution: string | null;
  location: string | null;
  targetRoles: string[];
  employmentTypes: string[];
  experienceBand: string | null;
  preferredWorkModes: string[];
  savedStep: number;
  completenessPercent: number;
  complete: boolean;
};

export type CandidateProfileInput = Omit<
  CandidateProfile,
  "completenessPercent" | "complete"
>;

export class ProfileApiError extends Error {
  readonly status: number;

  constructor(message: string, status: number) {
    super(message);
    this.name = "ProfileApiError";
    this.status = status;
  }
}

function apiUrl(path: string): string {
  const base = (process.env.NEXT_PUBLIC_API_BASE_URL ?? DEFAULT_BASE_URL).replace(
    /\/+$/,
    "",
  );
  return `${base}/api/v1${path}`;
}

function readCsrfCookie(): string | undefined {
  if (typeof document === "undefined") return undefined;
  const prefix = `${CSRF_COOKIE_NAME}=`;
  const value = document.cookie
    .split(";")
    .map((part) => part.trim())
    .find((part) => part.startsWith(prefix))
    ?.slice(prefix.length);
  if (!value) return undefined;
  try {
    return decodeURIComponent(value);
  } catch {
    return value;
  }
}

async function fail(response: Response): Promise<never> {
  let message = "We couldn't save your profile. Please try again.";
  try {
    const payload: unknown = await response.json();
    if (
      typeof payload === "object" &&
      payload !== null &&
      "detail" in payload &&
      typeof payload.detail === "string"
    ) {
      message = payload.detail;
    }
  } catch {
    // Keep a fixed, safe message when the response is not JSON.
  }
  throw new ProfileApiError(message, response.status);
}

export async function getCandidateProfile(): Promise<CandidateProfile> {
  const response = await fetch(apiUrl("/profile/me"), {
    credentials: "include",
    cache: "no-store",
  });
  if (!response.ok) return fail(response);
  return (await response.json()) as CandidateProfile;
}

export async function saveCandidateProfile(
  profile: CandidateProfileInput,
): Promise<CandidateProfile> {
  const csrfResponse = await fetch(apiUrl("/auth/csrf"), {
    credentials: "include",
    cache: "no-store",
  });
  if (!csrfResponse.ok) return fail(csrfResponse);
  const csrfPayload: unknown = await csrfResponse.json();
  const token =
    typeof csrfPayload === "object" &&
    csrfPayload !== null &&
    "token" in csrfPayload &&
    typeof csrfPayload.token === "string"
      ? csrfPayload.token
      : readCsrfCookie();
  if (!token) throw new ProfileApiError("Your session expired. Refresh and try again.", 401);

  const response = await fetch(apiUrl("/profile/me"), {
    method: "PUT",
    credentials: "include",
    cache: "no-store",
    headers: { "Content-Type": "application/json", "X-CSRF-TOKEN": token },
    body: JSON.stringify(profile),
  });
  if (!response.ok) return fail(response);
  return (await response.json()) as CandidateProfile;
}
