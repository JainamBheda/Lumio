import { api } from "./api-client.ts";

/** Where an address came from. Never "verified": Lumio can't promise an address works. */
export type ContactBadge = "PUBLISHED_BY_EMPLOYER" | "CHECKED_BY_LUMIO" | "GENERIC_INBOX";
export type ContactFlag = "DIFFERENT_DOMAIN" | "PERSONAL_MAILBOX" | "MAIL_UNCHECKED";
export type ContactType = "RECRUITER" | "HIRING_MANAGER" | "EMPLOYEE" | "GENERIC_INBOX" | "GENERAL_INBOX";
export type DiscoveryOutcome = "FOUND" | "GENERIC" | "NEEDS_USER";

export type ContactView = {
  id: string;
  email: string;
  name: string | null;
  role: string | null;
  type: ContactType;
  source: "JOB_POSTING" | "COMPANY_SITE" | "OPERATOR";
  sourceUrl: string;
  evidence: string | null;
  confidence: number;
  verification: string;
  badges: ContactBadge[];
  flags: ContactFlag[];
  checkedAt: string;
  fromThisListing: boolean;
};

export type DiscoveryStep = { step: string; status: string; count: number; detail: string; ms: number };

export type Discovery = {
  runId: string;
  jobId: string;
  companyId: string;
  company: string;
  domain: string | null;
  domainSource: string | null;
  outcome: DiscoveryOutcome;
  best: ContactView | null;
  others: ContactView[];
  steps: DiscoveryStep[];
  durationMs: number;
};

export type ListingBrief = { jobId: string; title: string; company: string; companyId: string; location: string | null; status: string };

export type StepStats = { step: string; ran: number; found: number; skipped: number; blocked: number; failed: number; hitRate: number };

export type DiscoveryStats = {
  days: number; runs: number; found: number; generic: number; needsUser: number; p50Ms: number; p95Ms: number; steps: StepStats[];
};

export type CompanyDomain = { companyId: string; name: string; website: string | null; domain: string | null; source: string | null };

export type OptOutStatus = { valid: boolean; suppressed: boolean };
export type OptOutResult = { suppressed: boolean; deleted: number };

const ADMIN = "/contacts/admin";

export function findListings(company: string): Promise<ListingBrief[]> {
  return api<ListingBrief[]>(`${ADMIN}/jobs?company=${encodeURIComponent(company.trim())}`);
}

export function discoverContact(jobId: string): Promise<Discovery> {
  return api<Discovery>(`${ADMIN}/discover`, { method: "POST", body: JSON.stringify({ jobId }) });
}

export function discoveryStats(days = 30): Promise<DiscoveryStats> {
  return api<DiscoveryStats>(`${ADMIN}/stats?days=${days}`);
}

export function setCompanyDomain(companyId: string, domain: string): Promise<CompanyDomain> {
  return api<CompanyDomain>(`${ADMIN}/companies/${encodeURIComponent(companyId)}/domain`, {
    method: "PUT", body: JSON.stringify({ domain: domain.trim() }),
  });
}

export function clearCompanyDomain(companyId: string): Promise<CompanyDomain> {
  return api<CompanyDomain>(`${ADMIN}/companies/${encodeURIComponent(companyId)}/domain`, { method: "DELETE" });
}

/** Public: whether an opt-out link is genuine and already used. */
export function optOutStatus(token: string): Promise<OptOutStatus> {
  return api<OptOutStatus>(`/opt-out?t=${encodeURIComponent(token)}`);
}

export function confirmOptOut(token: string, deleteData: boolean): Promise<OptOutResult> {
  return api<OptOutResult>("/opt-out", { method: "POST", body: JSON.stringify({ token, deleteData }) });
}

/** Always resolves the same way, whether or not Lumio holds the address. */
export function requestOptOutLink(email: string): Promise<void> {
  return api<void>("/opt-out/request", { method: "POST", body: JSON.stringify({ email: email.trim() }) });
}

export const BADGE_TEXT: Record<ContactBadge, string> = {
  PUBLISHED_BY_EMPLOYER: "Published by employer",
  CHECKED_BY_LUMIO: "Checked by Pentalamp team",
  GENERIC_INBOX: "Generic inbox",
};

export const FLAG_TEXT: Record<ContactFlag, string> = {
  DIFFERENT_DOMAIN: "Not on the employer's domain",
  PERSONAL_MAILBOX: "Personal mailbox",
  MAIL_UNCHECKED: "Mail server not checked",
};

export const TYPE_TEXT: Record<ContactType, string> = {
  RECRUITER: "Recruiter",
  HIRING_MANAGER: "Hiring manager",
  EMPLOYEE: "Person at the employer",
  GENERIC_INBOX: "Hiring inbox",
  GENERAL_INBOX: "General inbox",
};

export const OUTCOME_TEXT: Record<DiscoveryOutcome, string> = {
  FOUND: "Contact found",
  GENERIC: "Inbox only",
  NEEDS_USER: "Candidate adds one",
};

export const STEP_TEXT: Record<string, string> = {
  DOMAIN: "Employer's domain",
  CACHE: "Already known",
  JOB_POST: "The listing",
  COMPANY_SITE: "Employer's site",
  FINDER: "Address finder service",
  CHECKS: "Checks",
  CHOICE: "Suggestion",
};

const SOURCE_TEXT: Record<string, string> = {
  OPERATOR: "set by an operator",
  WEBSITE: "from the employer's website",
  CAREERS_PAGE: "from its careers page",
  APPLY_URL: "from its apply links",
  POSTING_EMAIL: "from addresses in its listings",
  POSTING_LINK: "from links in its listings",
};

export function stepName(step: string): string {
  return STEP_TEXT[step] ?? step;
}

/** good: something found or done; quiet: nothing to do or nothing there; bad: blocked or failed. */
export function stepTone(status: string): "good" | "quiet" | "bad" {
  if (["FOUND", "DONE", "GENERIC"].includes(status)) return "good";
  if (["BLOCKED", "FAILED"].includes(status)) return "bad";
  return "quiet";
}

export function statusText(status: string): string {
  const text = status.replaceAll("_", " ").toLowerCase();
  return text.charAt(0).toUpperCase() + text.slice(1);
}

export function confidenceText(confidence: number): string {
  return `${Math.round(confidence * 100)}% confidence`;
}

export function percent(rate: number): string {
  return `${Math.round(rate * 100)}%`;
}

export function domainText(domain: string | null, source: string | null): string {
  if (!domain) return "Not known yet";
  return source && SOURCE_TEXT[source] ? `${domain} (${SOURCE_TEXT[source]})` : domain;
}

/** The person, else the kind of mailbox: "Asha Rao, Talent Partner" or "Hiring inbox". */
export function contactTitle(contact: ContactView): string {
  if (contact.name) return contact.role ? `${contact.name}, ${contact.role}` : contact.name;
  return TYPE_TEXT[contact.type];
}

/** The first value of a search parameter, or "". */
export function tokenFromParam(value: string | string[] | undefined): string {
  const first = Array.isArray(value) ? value[0] : value;
  return typeof first === "string" ? first.trim() : "";
}

/** A quick check before asking the server; the server decides. */
export function looksLikeEmail(value: string): boolean {
  return /^[^\s@]{1,64}@[^\s@]+\.[^\s@]{2,}$/.test(value.trim()) && value.trim().length <= 254;
}
