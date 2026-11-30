import { apiBaseUrl, getCsrfToken } from "./auth-api.ts";

export type Job = {
  id: string; title: string; company: string; location: string | null; workMode: string;
  employmentType: string; source: string; sourceUrl: string; applyUrl: string;
  publishedAt: string | null; firstSeenAt: string; lastVerifiedAt: string; status: string; saved: boolean;
  eligibility: string; compatibilityScore: number; compatibilityExplanation: string; matchedSkills: string[]; missingSkills: string[];
};
export type JobDetail = { job: Job; description: string };
export type AppStage = "SAVED" | "APPLIED" | "INTERVIEW" | "OFFER" | "REJECTED" | "WITHDRAWN";
export type Application = { id: string; stage: AppStage; appliedAt: string | null; notes: string | null; createdAt: string; updatedAt: string; job: JobDetail; history: { id: string; fromStage: string | null; toStage: string; note: string | null; createdAt: string }[] };
export type Draft = { id: string; jobId: string; draftType: string; content: string; createdAt: string; updatedAt: string };
export type Readiness = { title: string; completenessPercent: number; explanation: string; checks: { name: string; weight: number; complete: boolean; status: string; guidance: string }[] };

async function api<T>(path: string, init: RequestInit = {}): Promise<T> {
  const headers = new Headers(init.headers);
  if (init.body !== undefined) headers.set("Content-Type", "application/json");
  if (init.method && !["GET", "HEAD"].includes(init.method.toUpperCase())) headers.set("X-CSRF-TOKEN", await getCsrfToken());
  const response = await fetch(`${apiBaseUrl()}/api/v1${path}`, { ...init, headers, credentials: "include", cache: "no-store" });
  if (!response.ok) {
    const payload = await response.json().catch(() => ({})) as { detail?: string; code?: string };
    const message = response.status === 401 ? "Sign in to continue." : payload.detail ?? "The request could not be completed.";
    throw new Error(message);
  }
  if (response.status === 204) return undefined as T;
  return response.json() as Promise<T>;
}

export async function searchJobs(filters: { query?: string; location?: string; employmentType?: string; workMode?: string } = {}) {
  const params = new URLSearchParams(Object.entries(filters).filter(([, value]) => Boolean(value)) as [string, string][]);
  return api<Job[]>(`/jobs${params.size ? `?${params}` : ""}`);
}
export const savedJobs = () => api<Job[]>("/jobs/saved");
export const getJob = (id: string) => api<JobDetail>(`/jobs/${id}`);
export const saveJob = (id: string) => api<void>(`/jobs/${id}/saved`, { method: "PUT" });
export const unsaveJob = (id: string) => api<void>(`/jobs/${id}/saved`, { method: "DELETE" });
export const applications = () => api<Application[]>("/applications");
export const createApplication = (jobId: string) => api<Application>("/applications", { method: "POST", body: JSON.stringify({ jobId, stage: "SAVED" }) });
export const updateApplication = (id: string, stage: AppStage, notes?: string) => api<Application>(`/applications/${id}`, { method: "PUT", body: JSON.stringify({ stage, notes }) });
export const deleteApplication = (id: string) => api<void>(`/applications/${id}`, { method: "DELETE" });
export const getReadiness = () => api<Readiness>("/resume/me/readiness");
export const drafts = () => api<Draft[]>("/outreach/drafts");
export const generateDraft = (jobId: string, draftType: string, consentToGemini: boolean) => api<Draft>("/outreach/drafts", { method: "POST", body: JSON.stringify({ jobId, draftType, consentToGemini }) });
export const editDraft = (id: string, content: string) => api<Draft>(`/outreach/drafts/${id}`, { method: "PUT", body: JSON.stringify({ content }) });
export const deleteDraft = (id: string) => api<void>(`/outreach/drafts/${id}`, { method: "DELETE" });
