import { apiBaseUrl, getCsrfToken } from "./auth-api.ts";

export type Job = {
  id: string; title: string; company: string; location: string | null; workMode: string;
  employmentType: string; source: string; sourceUrl: string; applyUrl: string;
  publishedAt: string | null; firstSeenAt: string; lastVerifiedAt: string; status: string; saved: boolean;
  eligibility: string; compatibilityScore: number | null; compatibilityExplanation: string; matchedSkills: string[]; missingSkills: string[];
  eligibilityChecks: { rule: string; result: string; stated: boolean; reason: string; evidence: string | null }[];
  preferenceChecks: { preference: string; result: string; reason: string }[];
  scoreBreakdown: { name: string; weight: number; percent: number }[]; missingData: string[];
  skillEvidence: { skill: string; jobEvidence: string; candidateEvidence: string | null }[]; scoreVersion: string;
};
export type JobDetail = { job: Job; description: string; compensation: string | null };
export type AppStage = "SAVED" | "PREPARING" | "APPLIED" | "ASSESSMENT" | "INTERVIEW" | "OFFER" | "REJECTED" | "WITHDRAWN" | "CLOSED_NO_RESPONSE";
export type Application = { id: string; stage: AppStage; appliedAt: string | null; notes: string | null; createdAt: string; updatedAt: string; job: JobDetail; history: { id: string; fromStage: string | null; toStage: string; note: string | null; createdAt: string }[]; allowedStages: AppStage[]; canUndo: boolean };
export type Reminder = { id: string; applicationId: string; dueAt: string; timezone: string; status: "OPEN" | "SNOOZED" | "COMPLETED"; snoozedUntil: string | null; completedAt: string | null; note: string | null; createdAt: string };
export type JobAnalysis = { schemaVersion: string; roleFamily: {value:string;evidence:string;confidence:number}|null; seniority:{value:string;evidence:string;confidence:number}|null; experience:{minimumYears:number;maximumYears:number|null;evidence:string;confidence:number}|null; requiredSkills:{value:string;evidence:string;confidence:number}[]; preferredSkills:{value:string;evidence:string;confidence:number}[]; mentionedSkills:{value:string;evidence:string;confidence:number}[]; responsibilities:{value:string;evidence:string;confidence:number}[]; education:{value:string;evidence:string;confidence:number}|null; location:{value:string;evidence:string;confidence:number}|null; employmentType:{value:string;evidence:string;confidence:number}|null; salary:{value:string;evidence:string;confidence:number}|null };
export type UserMetrics = { savedJobs: number; applicationsByStage: Record<string,number>; remindersOpen: number; drafts: number; feedbackSubmitted: number };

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

export type JobFilters = { query?: string; location?: string; employmentType?: string; workMode?: string; source?: string; postedWithinDays?: string; experienceMax?: string; graduationYear?: string; eligibility?: string; sort?: string; page?: number; size?: number };
export type JobPage = { items: Job[]; total: number; page: number; size: number; truncated: boolean };

export async function searchJobs(filters: JobFilters = {}) {
  const params = new URLSearchParams(Object.entries(filters).filter(([, value]) => value !== undefined && value !== "").map(([key, value]) => [key, String(value)]));
  return api<JobPage>(`/jobs${params.size ? `?${params}` : ""}`);
}
export const savedJobs = () => api<Job[]>("/jobs/saved");
export const getJob = (id: string) => api<JobDetail>(`/jobs/${id}`);
export const saveJob = (id: string) => api<void>(`/jobs/${id}/saved`, { method: "PUT" });
export const unsaveJob = (id: string) => api<void>(`/jobs/${id}/saved`, { method: "DELETE" });
export const applications = () => api<Application[]>("/applications");
export const createApplication = (jobId: string) => api<Application>("/applications", { method: "POST", body: JSON.stringify({ jobId, stage: "SAVED" }) });
export const updateApplication = (id: string, stage: AppStage, notes?: string) => api<Application>(`/applications/${id}`, { method: "PUT", body: JSON.stringify({ stage, notes }) });
export const deleteApplication = (id: string) => api<void>(`/applications/${id}`, { method: "DELETE" });
export const drafts = () => api<Draft[]>("/outreach/drafts");
export const deleteDraft = (id: string) => api<void>(`/outreach/drafts/${id}`, { method: "DELETE" });
export const importJob = (job: {url:string;title:string;company:string;location?:string;employmentType?:string;workMode?:string;description?:string}) => api<Job>("/jobs/imports",{method:"POST",body:JSON.stringify(job)});
export const getJobAnalysis = (id:string) => api<JobAnalysis>(`/jobs/${id}/analysis`);
export const reminders = () => api<Reminder[]>("/reminders");
export const createReminder = (reminder:{applicationId:string;dueAt:string;timezone:string;note?:string}) => api<Reminder>("/reminders",{method:"POST",body:JSON.stringify(reminder)});
export const completeReminder = (id:string) => api<Reminder>(`/reminders/${id}/complete`,{method:"POST"});
export const snoozeReminder = (id:string,snoozedUntil:string) => api<Reminder>(`/reminders/${id}/snooze`,{method:"POST",body:JSON.stringify({snoozedUntil})});
export const deleteReminder = (id:string) => api<void>(`/reminders/${id}`,{method:"DELETE"});
export const submitFeedback = (feedback:{category:string;rating:number;comment?:string;jobId?:string}) => api<void>("/feedback",{method:"POST",body:JSON.stringify(feedback)});
export const myMetrics = () => api<UserMetrics>("/metrics/me");
export const companyContacts = (company:string) => api<PublicContact[]>(`/contacts?company=${encodeURIComponent(company)}`);
export type AdminMetrics = {accounts:number;jobs:number;sources:number;applications:number;feedbackResponses:number;verifiedContactRecords:number;aiCalls:number;aiInputTokens:number;aiOutputTokens:number;aiEstimatedCost:number};
export const adminSources = () => api<SourceHealth[]>("/admin/job-sources");
export const enableSource = (id:string) => api<void>(`/admin/job-sources/${id}/enable`,{method:"POST"});
export type ReviewListing = {id:string;title:string;company:string;location:string|null;sourceUrl:string;firstSeenAt:string};
export const listingsNeedingReview = () => api<ReviewListing[]>("/admin/job-sources/needs-review");
export const approveListing = (id:string) => api<void>(`/admin/job-sources/needs-review/${id}/approve`,{method:"POST"});
export const disableSource = (id:string) => api<void>(`/admin/job-sources/${id}/disable`,{method:"POST"});
export const adminMetrics = () => api<AdminMetrics>("/admin/metrics");
export type SupplyDay = { date: string; added: number; closed: number; runsSucceeded: number; runsFailed: number };
export type SupplyOverview = {
  generatedAt: string;
  listings: { visible: number; awaitingReview: number; addedLast7Days: number; closedLast7Days: number; expiringNext7Days: number };
  freshness: { checkedLastDay: number; checkedLastWeek: number; unconfirmed: number };
  providers: { provider: string; sources: number; visibleListings: number }[];
  sourceHealth: Record<string, number>;
  days: SupplyDay[];
  recentFailures: { runId: string; sourceId: string; sourceName: string; errorSummary: string | null; at: string }[];
};
export const jobSupplyOverview = () => api<SupplyOverview>("/admin/job-sources/overview");
export type SourceRun = {id:string;status:string;discovered:number;created:number;updated:number;closed:number;skipped:number;failed:number;durationMs:number|null;rateLimitResponses:number;completedAt:string|null;errorSummary:string|null};
export type SourceHealth = {id:string;company:string;website:string|null;industry:string|null;careersUrl:string|null;provider:string;boardId:string;enabled:boolean;termsReviewed:boolean;indiaOnly:boolean;policyStatus:string;policyNote:string|null;verificationStatus:string;lastVerifiedAt:string|null;lastVerifiedCount:number|null;lastSuccessfulRunAt:string|null;lastError:string|null;activeJobs:number;lastRun:SourceRun|null;health:string;consecutiveFailures:number;jobsAddedLast7Days:number;nextSyncAt:string|null};
export type SourceAudit = {actor:string;action:string;detail:string|null;createdAt:string};
export type IngestionRun = {id:string;sourceId:string;status:string;created:number;updated:number;errorSummary:string|null};
export const syncSource = (id:string) => api<IngestionRun>(`/admin/job-sources/${id}/sync`,{method:"POST"});
export const createSource = (source:{company:string;provider:string;boardId:string;careersUrl?:string;website?:string;industry?:string}) => api<SourceHealth>("/admin/job-sources",{method:"POST",body:JSON.stringify(source)});
export const verifySource = (id:string) => api<SourceHealth>(`/admin/job-sources/${id}/verify`,{method:"POST"});
export const reviewSource = (id:string,decision:"APPROVED"|"REJECTED"|"PENDING",note:string) => api<SourceHealth>(`/admin/job-sources/${id}/review`,{method:"POST",body:JSON.stringify({decision,note})});
export type BoardCandidate = { provider: string; boardId: string; postings: number | null; error: string | null };
export type BoardDiscovery = { pageUrl: string; candidates: BoardCandidate[]; note: string | null };
/** Reads a careers page and the boards it links to. Stores nothing. */
export const discoverBoards = (careersUrl: string) => api<BoardDiscovery>("/admin/job-sources/discover", { method: "POST", body: JSON.stringify({ careersUrl }) });
export const importSourceRegistry = () => api<{added:number;skipped:number}>("/admin/job-sources/import-registry",{method:"POST"});
export const sourceAudit = (id:string) => api<SourceAudit[]>(`/admin/job-sources/${id}/audit`);
export type ReadinessDeduction = { key: string; message: string; evidence: string | null };
export type ReadinessDimension = { key: string; name: string; weight: number; percent: number | null; positives: string[]; deductions: ReadinessDeduction[] };
export type Readiness = { confirmed: boolean; report: { version: string; total: number | null; dimensions: ReadinessDimension[] } | null; dismissed: number; disclaimer: string };
export const getReadiness = (jobId?: string) => api<Readiness>(`/resume/me/readiness${jobId ? `?jobId=${encodeURIComponent(jobId)}` : ""}`);
export const dismissRecommendation = (key: string) => api<void>(`/resume/me/readiness/dismissals/${encodeURIComponent(key)}`, { method: "PUT" });
export const restoreRecommendations = () => api<void>("/resume/me/readiness/dismissals", { method: "DELETE" });
export const undoApplication = (id: string) => api<Application>(`/applications/${id}/undo`, { method: "POST" });
export type ReminderNotice = { id: string; reminderId: string; applicationId: string; note: string | null; timezone: string; dueAt: string };
export const reminderNotices = () => api<ReminderNotice[]>("/reminders/notifications");
export const readNotice = (id: string) => api<void>(`/reminders/notifications/${id}/read`, { method: "POST" });
export const reminderPreferences = () => api<{ inAppEnabled: boolean }>("/reminders/preferences");
export const saveReminderPreferences = (inAppEnabled: boolean) => api<{ inAppEnabled: boolean }>("/reminders/preferences", { method: "PUT", body: JSON.stringify({ inAppEnabled }) });
export type Draft = { id: string; jobId: string; draftType: string; subject: string | null; content: string; generator: string; version: number; createdAt: string; updatedAt: string; aiModel: string; notice: string | null };
export type OutreachOptions = { available: boolean; provider: string | null; remaining: number };
export const outreachOptions = () => api<OutreachOptions>("/outreach/options");
export const generateDraft = (jobId: string, draftType: string, useAi: boolean, consent: boolean) => api<Draft>("/outreach/drafts", { method: "POST", body: JSON.stringify({ jobId, draftType, useAi, consent }) });
export const regenerateDraft = (id: string) => api<Draft>(`/outreach/drafts/${id}/regenerate`, { method: "POST", body: JSON.stringify({ useAi: false, consent: false }) });
export const editDraft = (id: string, content: string, subject?: string) => api<Draft>(`/outreach/drafts/${id}`, { method: "PUT", body: JSON.stringify({ content, subject }) });
export type PublicContact = { id: string; displayName: string | null; role: string | null; publicEmail: string | null; publicProfileUrl: string | null; sourceUrl: string; evidenceNote: string | null; confidence: number; verifiedAt: string };
export const createVerifiedContact = (contact: { company: string; displayName?: string; role?: string; publicEmail?: string; publicProfileUrl?: string; sourceUrl: string; evidenceNote: string; confidence: number; verified: boolean }) => api<{ id: string }>("/contacts/admin", { method: "POST", body: JSON.stringify(contact) });
export const reportContact = (id: string, reason: string) => api<void>(`/contacts/${id}/reports`, { method: "POST", body: JSON.stringify({ reason }) });
export const reportJob = (id: string, reason: string) => api<void>(`/jobs/${id}/reports`, { method: "POST", body: JSON.stringify({ reason }) });
export type JobReport = { id: string; jobId: string; title: string; sourceUrl: string; reason: string; note: string | null; createdAt: string };
export type ContactReport = { id: string; contactId: string | null; company: string | null; contact: string | null; reason: string; note: string | null; createdAt: string };
export type EventCount = { name: string; total: number; accounts: number };
export const jobReports = () => api<JobReport[]>("/admin/job-reports");
export const resolveJobReport = (id: string, remove: boolean) => api<void>(`/admin/job-reports/${id}?remove=${remove}`, { method: "POST" });
export const contactReports = () => api<ContactReport[]>("/contacts/admin/reports");
export const resolveContactReport = (id: string, remove: boolean) => api<void>(`/contacts/admin/reports/${id}?remove=${remove}`, { method: "POST" });
export const productEvents = () => api<EventCount[]>("/admin/metrics/events");
export const exportAccount = () => api<Record<string, unknown>>("/account/export");
export const deleteAccount = (confirmation: string) => api<{ status: string }>("/account/delete", { method: "POST", body: JSON.stringify({ confirmation }) });
