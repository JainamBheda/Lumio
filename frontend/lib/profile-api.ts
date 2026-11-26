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
  readonly fieldErrors: Record<string, string>;

  constructor(message: string, status: number, fieldErrors: Record<string, string> = {}) {
    super(message);
    this.name = "ProfileApiError";
    this.status = status;
    this.fieldErrors = fieldErrors;
  }
}

const validationMessages: Record<string, string> = {
  fullName: "Enter a name of 120 characters or fewer.",
  graduationYear: "Enter a graduation year between 1950 and 2100.",
  degree: "Enter a degree of 120 characters or fewer.",
  fieldOfStudy: "Enter a field of study of 120 characters or fewer.",
  institution: "Enter an institution of 160 characters or fewer.",
  location: "Enter a location of 160 characters or fewer.",
  targetRoles: "Review your target roles and remove any empty or overly long entries.",
  employmentTypes: "Choose from the listed employment types.",
  experienceBand: "Choose an experience band from the list.",
  preferredWorkModes: "Choose from the listed work modes.",
  savedStep: "Your saved onboarding step is invalid. Refresh and try again.",
};

function validationFieldErrors(payload: unknown): Record<string, string> {
  if (typeof payload !== "object" || payload === null || !("violations" in payload) || !Array.isArray(payload.violations)) return {};
  const errors: Record<string, string> = {};
  for (const violation of payload.violations) {
    if (typeof violation !== "object" || violation === null || !("field" in violation) || typeof violation.field !== "string") continue;
    const field = (violation.field.split(".").at(-1) ?? "").replace(/\[\d+\]$/, "");
    if (field in validationMessages) errors[field] = validationMessages[field];
  }
  return errors;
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
  let fieldErrors: Record<string, string> = {};
  try {
    const payload: unknown = await response.json();
    fieldErrors = validationFieldErrors(payload);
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
  throw new ProfileApiError(message, response.status, fieldErrors);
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
    body: JSON.stringify({
      ...profile,
      institution: profile.institution?.trim() || null,
      location: profile.location?.trim() || null,
      experienceBand: profile.experienceBand?.trim() || null,
    }),
  });
  if (!response.ok) return fail(response);
  return (await response.json()) as CandidateProfile;
}
