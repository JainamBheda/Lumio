import { getCsrfToken } from "./auth-api.ts";
import { resumeApiUrl, ResumeApiError, resumeApiSafeMessage } from "./resume-api.ts";

export type FieldValue = {
  extractedValue: string;
  normalizedValue: string;
  candidateConfirmedValue: string | null;
  originalText: string;
  sourceSection: string;
  evidenceSnippet: string;
  extractionMethod: "DETERMINISTIC" | "AI" | "MANUAL";
  confidence: number;
  validationStatus: "VALID" | "NEEDS_REVIEW" | "INVALID" | "MISSING";
};
export type ReviewData = {
  identity: Record<string, string | string[] | null>;
  education: Record<string, string | string[] | null>[];
  experience: Record<string, string | string[] | null>[];
  projects: Record<string, string | string[] | null>[];
  skills: string[];
  certifications: Record<string, string | string[] | null>[];
  achievements: Record<string, string | string[] | null>[];
};
export type ResumeExtraction = {
  resumeId: string;
  schemaVersion: string;
  extractionStatus: string;
  reviewStatus: "PENDING_REVIEW" | "IN_REVIEW" | "CONFIRMED" | "NEEDS_MANUAL_REVIEW";
  extractedData: Record<string, unknown>;
  reviewData: ReviewData;
  confirmedData: ReviewData | null;
  createdAt: string;
  updatedAt: string;
  confirmedAt: string | null;
};

/** Drops the blank lines and skills left over from editing, ready to save. */
export function withoutBlankItems(review: ReviewData): ReviewData {
  const clean = (entry: Record<string, string | string[] | null>) => Object.fromEntries(Object.entries(entry).map(
    ([field, value]) => [field, Array.isArray(value) ? value.map((item) => item.trim()).filter(Boolean) : value]));
  return {
    identity: clean(review.identity),
    education: review.education.map(clean),
    experience: review.experience.map(clean),
    projects: review.projects.map(clean),
    skills: review.skills.map((skill) => skill.trim()).filter(Boolean),
    certifications: review.certifications.map(clean),
    achievements: review.achievements.map(clean),
  };
}

const endpoint = `${resumeApiUrl()}/extraction`;
async function fail(response: Response): Promise<ResumeApiError> {
  let code: unknown;
  try { code = (await response.json() as { code?: unknown }).code; } catch { /* fixed safe copy */ }
  return new ResumeApiError(resumeApiSafeMessage(code, response.status), response.status,
    typeof code === "string" ? code : "REQUEST_FAILED");
}
async function request<T = ResumeExtraction>(path = "", method = "GET", body?: unknown): Promise<T> {
  const headers: Record<string, string> = {};
  // Every state-changing request needs the token, whether or not it carries a body.
  if (method !== "GET") {
    try { headers["X-CSRF-TOKEN"] = await getCsrfToken(); }
    catch { throw new ResumeApiError("Your session expired. Sign in again and retry.", 401, "UNAUTHORIZED"); }
  }
  if (body !== undefined) headers["Content-Type"] = "application/json";
  const response = await fetch(`${endpoint}${path}`, {
    method, credentials: "include", cache: "no-store", headers,
    ...(body === undefined ? {} : { body: JSON.stringify(body) }),
  });
  if (!response.ok) throw await fail(response);
  return await response.json() as T;
}
export const startResumeExtraction = () => request("", "POST");
export const getResumeExtraction = () => request();
export const saveResumeReview = (reviewData: ReviewData) => request("/review", "PUT", { reviewData });
export const confirmResumeReview = () => request("/confirm", "POST", {});
export const reopenResumeReview = () => request("/reopen", "POST", {});
/** Saves a correction to confirmed details and confirms them again, in one step on the server. */
export const correctResumeReview = (reviewData: ReviewData) => request("/confirmed", "PUT", { reviewData });

/** One wording fix to accept or ignore. `field` is null for a skill, `item` when the field isn't a list; an empty `after` removes a repeat. */
export type ResumeSuggestion = {
  section: "identity" | "experience" | "projects" | "education" | "skills";
  index: number; field: string | null; item: number | null; before: string; after: string; reasons: string[];
};
export const getResumeSuggestions = () => request<ResumeSuggestion[]>("/suggestions");
