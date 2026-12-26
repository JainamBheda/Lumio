import { api } from "./api-client.ts";
import { apiBaseUrl } from "./auth-api.ts";

export type Job = {
  id: string; title: string; company: string; location: string | null; workMode: string;
  employmentType: string; source: string; sourceUrl: string; applyUrl: string;
  publishedAt: string | null; firstSeenAt: string; lastVerifiedAt: string; status: string; saved: boolean;
  eligibility: string; compatibilityScore: number | null; compatibilityExplanation: string; matchedSkills: string[]; missingSkills: string[];
  eligibilityChecks: { rule: string; result: string; stated: boolean; reason: string; evidence: string | null }[];
  preferenceChecks: { preference: string; result: string; reason: string }[];
  scoreBreakdown: { name: string; weight: number; percent: number }[]; missingData: string[];
  skillEvidence: { skill: string; jobEvidence: string; candidateEvidence: string | null }[]; scoreVersion: string;
  /** The employer, and whether its logo (read from its own site) is available. */
  companyId?: string; companyLogo?: boolean;
};
/** The employer's website, and headquarters and size from Wikidata (wikidataId says which entry). Absent when unknown. */
export type CompanyFacts = {
  website: string | null; hqLocation: string | null; hqCountry: string | null;
  employees: number | null; employeesAsOf: string | null; wikidataId: string | null;
};
export type JobDetail = { job: Job; description: string; compensation: string | null; company?: CompanyFacts | null; hasContact?: boolean | null };
export type AppStage = "SAVED" | "PREPARING" | "APPLIED" | "ASSESSMENT" | "INTERVIEW" | "OFFER" | "REJECTED" | "WITHDRAWN" | "CLOSED_NO_RESPONSE";
export type Application = { id: string; stage: AppStage; appliedAt: string | null; notes: string | null; createdAt: string; updatedAt: string; job: JobDetail; history: { id: string; fromStage: string | null; toStage: string; note: string | null; createdAt: string }[]; allowedStages: AppStage[]; canUndo: boolean };
export type Reminder = { id: string; applicationId: string; dueAt: string; timezone: string; status: "OPEN" | "SNOOZED" | "COMPLETED"; snoozedUntil: string | null; completedAt: string | null; note: string | null; createdAt: string };
export type JobAnalysis = { schemaVersion: string; roleFamily: {value:string;evidence:string;confidence:number}|null; seniority:{value:string;evidence:string;confidence:number}|null; experience:{minimumYears:number;maximumYears:number|null;evidence:string;confidence:number}|null; requiredSkills:{value:string;evidence:string;confidence:number}[]; preferredSkills:{value:string;evidence:string;confidence:number}[]; mentionedSkills:{value:string;evidence:string;confidence:number}[]; responsibilities:{value:string;evidence:string;confidence:number}[]; education:{value:string;evidence:string;confidence:number}|null; location:{value:string;evidence:string;confidence:number}|null; employmentType:{value:string;evidence:string;confidence:number}|null; salary:{value:string;evidence:string;confidence:number}|null };
export type UserMetrics = { savedJobs: number; applicationsByStage: Record<string,number>; remindersOpen: number; drafts: number; feedbackSubmitted: number };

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
export type BoardCandidate = {
  provider: string; boardId: string; postings: number | null; indiaPostings: number | null; error: string | null;
};
export type BoardDiscovery = { pageUrl: string; candidates: BoardCandidate[]; note: string | null };
/** Reads a careers page and the boards it links to. Stores nothing. */
export const discoverBoards = (careersUrl: string) => api<BoardDiscovery>("/admin/job-sources/discover", { method: "POST", body: JSON.stringify({ careersUrl }) });
export const importSourceRegistry = () => api<{added:number;skipped:number}>("/admin/job-sources/import-registry",{method:"POST"});

/** One board search over the Common Crawl index. */
export type BoardSearchRun = {
  id: string; requestedBy: string; providers: string[]; revalidate: boolean;
  status: "QUEUED" | "RUNNING" | "COMPLETED" | "FAILED"; indexId: string | null;
  urlsRead: number; boardsFound: number; boardsChecked: number; sourcesAdded: number; sourcesDisabled: number;
  notes: string | null; error: string | null; createdAt: string; startedAt: string | null; completedAt: string | null;
};
export type BoardSearchCheck = {
  provider: string; boardId: string; outcome: "ADDED" | "EXISTS" | "LEFT_OUT" | "NO_INDIA" | "EMPTY" | "FAILED";
  listings: number | null; indiaListings: number | null;
  /** Software roles among the India listings, and those of them a fresher could apply for. Null when not counted. */
  softwareListings: number | null; fresherSoftwareListings: number | null;
  detail: string | null; checkedAt: string;
};
/** The search that starts by itself. `everyDays` 0, or no providers, means there is none. */
export type BoardSearchSchedule = { everyDays: number; providers: string[] };
export type BoardSearchOverview = {
  runs: BoardSearchRun[]; recent: BoardSearchCheck[]; outcomes: Record<string, number>;
  limits: { indexRecords: number; maxChecks: number; maxAdded: number; recheckDays: number };
  schedule: BoardSearchSchedule;
};
export const boardSearch = () => api<BoardSearchOverview>("/admin/job-sources/board-search");
/** Queues a run; only one waits or runs at a time. */
export const startBoardSearch = (providers: string[], revalidate: boolean) =>
  api<BoardSearchRun>("/admin/job-sources/board-search", { method: "POST", body: JSON.stringify({ providers, revalidate }) });

/** The admin "Outreach operations" panel. Counts and codes only. */
export type CodeCount = { code: string; count: number };
export type OutreachOperations = {
  days: number; since: string;
  contacts: {
    days: number; runs: number; found: number; generic: number; needsUser: number; p50Ms: number; p95Ms: number;
    steps: { step: string; ran: number; found: number; skipped: number; blocked: number; failed: number; hitRate: number }[];
  };
  drafting: {
    drafts: Record<string, number>; readyBy: Record<string, number>; timedDrafts: number; readyP50Ms: number; readyP95Ms: number;
    draftProblems: CodeCount[]; sends: Record<string, number>; sendErrors: CodeCount[]; pausedQueues: CodeCount[];
  };
  ai: {
    calls: number; completed: number; failed: number; rejected: number; inputTokens: number; cachedInputTokens: number;
    outputTokens: number; estimatedCost: number; tokensPerCall: number | null; costPerReadyDraft: number | null;
  };
  credits: { spent: number; spends: number; refunded: number; granted: number; toppedUp: number; adjusted: number; heldNow: number };
};
export const outreachOperations = (days = 30) => api<OutreachOperations>(`/admin/outreach/operations?days=${days}`);

const LOGO_TYPES = /^image\/(png|jpeg|gif|webp|x-icon)(;|$)/i;

/**
 * An employer's logo, read from its own site and served by Lumio, or null when there is none or it isn't an
 * accepted image. Fetched with the session like other API calls; the browser may cache it for a day.
 */
export async function loadCompanyLogo(companyId: string): Promise<Blob | null> {
  try {
    const response = await fetch(`${apiBaseUrl()}/api/v1/companies/${encodeURIComponent(companyId)}/logo`, { credentials: "include" });
    if (!response.ok || !LOGO_TYPES.test(response.headers.get("Content-Type") ?? "")) return null;
    return await response.blob();
  } catch {
    return null;
  }
}

/** "1,200 employees (Wikidata, March 2025)" style text for a job page, or null when nothing is known. */
export function companySizeText(facts: CompanyFacts | null | undefined): string | null {
  if (!facts?.employees) return null;
  const count = `${facts.employees.toLocaleString("en-IN")} employee${facts.employees === 1 ? "" : "s"}`;
  if (!facts.employeesAsOf) return count;
  const asOf = new Date(`${facts.employeesAsOf}T00:00:00Z`);
  return Number.isNaN(asOf.getTime()) ? count
    : `${count} as of ${asOf.toLocaleDateString("en-IN", { month: "long", year: "numeric", timeZone: "UTC" })}`;
}

/** "Pune, India" from what Wikidata gives, without repeating the country. */
export function headquartersText(facts: CompanyFacts | null | undefined): string | null {
  const place = facts?.hqLocation?.trim();
  const country = facts?.hqCountry?.trim();
  if (!place) return country || null;
  return country && !place.toLowerCase().includes(country.toLowerCase()) ? `${place}, ${country}` : place;
}

export const wikidataUrl = (id: string) => `https://www.wikidata.org/wiki/${encodeURIComponent(id)}`;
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
