import { api } from "./api-client.ts";

export type MatchTab = "MATCHES" | "SAVED" | "HIDDEN";
export type MatchSort = "BEST" | "RECENT";
export type MatchLabel = "STRONG" | "GOOD" | "FAIR";
export type JobLevel = "INTERN" | "ENTRY" | "JUNIOR" | "MID" | "SENIOR";

export type TitleSignal = { fit: "STRONG" | "PARTIAL" | "WEAK" | "OFF_TARGET" | "UNKNOWN"; target: string | null; detail: string };
export type ExperienceSignal = {
  fit: "MEETS" | "CLOSE" | "BELOW" | "ABOVE" | "UNKNOWN";
  askedMinYears: number | null; askedMaxYears: number | null; candidateMonths: number | null; detail: string;
};
export type SkillsSignal = { fit: "STRONG" | "PARTIAL" | "WEAK" | "UNKNOWN"; matched: number; total: number; detail: string };
export type Signals = { title: TitleSignal; experience: ExperienceSignal; skills: SkillsSignal };

/** `label` is null below Fair or outside your target titles; Saved and Hidden can hold such listings. */
export type MatchCard = {
  id: string; title: string; company: string; location: string | null; workMode: string; employmentType: string;
  level: JobLevel | null; postedAt: string | null; status: string; saved: boolean; hidden: boolean;
  score: number | null; label: MatchLabel | null; eligibility: string; signals: Signals;
  matchedSkills: string[]; missingSkills: string[]; explanation: string | null;
  source: string; sourceUrl: string; applyUrl: string; lastVerifiedAt: string;
  /** The employer, and whether its logo (read from its own site) is available. */
  companyId?: string; companyLogo?: boolean;
  /**
   * The employer has a hiring address Lumio found published (in a listing or on its own site) or the Lumio team
   * checked, so an email can be drafted. Never shown as "verified".
   */
  hasContact: boolean;
};
export type MatchCounts = { matches: number; saved: number; hidden: number };
export type MatchStatus = { hasSkills: boolean; hasTargetTitles: boolean; scoreVersion: string };
export type MatchPage = { items: MatchCard[]; nextCursor: string | null; counts: MatchCounts; status: MatchStatus };

/** `email` WITH_EMAIL keeps only listings whose employer has a hiring address Lumio can draft to. */
export type MatchFilters = {
  role: string; location: string; workMode: "" | "ONSITE" | "HYBRID" | "REMOTE"; posted: "" | "1" | "7" | "30"; level: "" | JobLevel;
  email: "" | "WITH_EMAIL";
};
export const EMPTY_FILTERS: MatchFilters = { role: "", location: "", workMode: "", posted: "", level: "", email: "" };

export type Checklist = { resumeConfirmed: boolean; dismissed: boolean };

export const PAGE_SIZE = 20;

export function matchesQuery(tab: MatchTab, filters: MatchFilters, sort: MatchSort, cursor: string | null, limit = PAGE_SIZE): string {
  const params = new URLSearchParams({ tab, limit: String(limit) });
  if (tab === "MATCHES") params.set("sort", sort);
  if (filters.role.trim()) params.set("role", filters.role.trim());
  if (filters.location.trim()) params.set("location", filters.location.trim());
  if (filters.workMode) params.set("workMode", filters.workMode);
  if (filters.posted) params.set("posted", filters.posted);
  if (filters.level) params.set("level", filters.level);
  if (filters.email === "WITH_EMAIL") params.set("withEmail", "true");
  if (cursor) params.set("cursor", cursor);
  return params.toString();
}

export const getMatches = (tab: MatchTab, filters: MatchFilters, sort: MatchSort, cursor: string | null) =>
  api<MatchPage>(`/matches?${matchesQuery(tab, filters, sort, cursor)}`);
export const refreshMatches = () => api<{ outcome: string; matches: number }>("/matches/refresh", { method: "POST" });
export const hideMatch = (id: string) => api<void>(`/matches/${id}/hidden`, { method: "PUT" });
export const unhideMatch = (id: string) => api<void>(`/matches/${id}/hidden`, { method: "DELETE" });
export const getChecklist = () => api<Checklist>("/profile/me/checklist");
export const setChecklistDismissed = (dismissed: boolean) =>
  api<Checklist>("/profile/me/checklist", { method: "PUT", body: JSON.stringify({ dismissed }) });

/** The tab in the address bar: `?tab=saved` and friends, anything else is Matches. */
export function tabFromParam(value: string | null): MatchTab {
  const upper = (value ?? "").toUpperCase();
  return upper === "SAVED" || upper === "HIDDEN" ? upper : "MATCHES";
}
export const tabParam = (tab: MatchTab) => (tab === "MATCHES" ? "" : `?tab=${tab.toLowerCase()}`);

export const activeFilters = (filters: MatchFilters) => Object.values(filters).filter((value) => value.trim() !== "").length;

const LABELS: Record<MatchLabel, string> = { STRONG: "Strong match", GOOD: "Good match", FAIR: "Fair match" };
export const labelText = (label: MatchLabel | null) => (label ? LABELS[label] : "Below your match range");

const LEVELS: Record<JobLevel, string> = { INTERN: "Internship", ENTRY: "Entry level", JUNIOR: "Junior", MID: "Mid level", SENIOR: "Senior" };
export const levelText = (level: JobLevel | null) => (level ? LEVELS[level] : null);
export const LEVEL_OPTIONS = Object.entries(LEVELS) as [JobLevel, string][];

const MODES: Record<string, string> = { ONSITE: "On-site", HYBRID: "Hybrid", REMOTE: "Remote" };
const TYPES: Record<string, string> = { FULL_TIME: "Full time", PART_TIME: "Part time", INTERNSHIP: "Internship", CONTRACT: "Contract" };

/** Location, work mode, type and level, leaving out whatever the listing doesn't say or repeats. */
export function metaLine(card: Pick<MatchCard, "location" | "workMode" | "employmentType" | "level">): string {
  const type = TYPES[card.employmentType];
  const level = levelText(card.level);
  return [card.location, MODES[card.workMode], type, level === type ? null : level].filter(Boolean).join(" · ");
}

/** Up to two initials for a company without a logo. */
export function monogram(company: string): string {
  const words = company.replace(/[^\p{L}\p{N}\s]/gu, " ").split(/\s+/).filter(Boolean);
  if (words.length === 0) return "?";
  const letters = words.length === 1 ? words[0].slice(0, 2) : words[0][0] + words[1][0];
  return letters.toUpperCase();
}

const DAY = 24 * 60 * 60 * 1000;
export function postedAgo(postedAt: string | null, now = Date.now()): string | null {
  if (!postedAt) return null;
  const days = Math.max(0, Math.floor((now - new Date(postedAt).getTime()) / DAY));
  if (days === 0) return "Posted today";
  if (days === 1) return "Posted yesterday";
  if (days < 14) return `Posted ${days} days ago`;
  if (days < 60) return `Posted ${Math.floor(days / 7)} weeks ago`;
  return `Posted ${Math.floor(days / 30)} months ago`;
}

/** Matched skills first, then missing ones, up to `max`; the rest are counted. */
export function skillChips(matched: string[], missing: string[], max = 6) {
  const all = [...matched.map((name) => ({ name, held: true })), ...missing.map((name) => ({ name, held: false }))];
  return { shown: all.slice(0, max), more: Math.max(0, all.length - max) };
}

export type Tone = "good" | "partial" | "weak" | "unknown";
const TONES: Record<string, Tone> = {
  STRONG: "good", MEETS: "good", PARTIAL: "partial", CLOSE: "partial", ABOVE: "partial",
  WEAK: "weak", BELOW: "weak", OFF_TARGET: "weak", UNKNOWN: "unknown",
};
export const signalTone = (fit: string): Tone => TONES[fit] ?? "unknown";

/** Appends a page, skipping anything already listed. */
export function appendPage(current: MatchCard[], next: MatchCard[]): MatchCard[] {
  const seen = new Set(current.map((item) => item.id));
  return [...current, ...next.filter((item) => !seen.has(item.id))];
}

export type MatchChange = "save" | "unsave" | "hide" | "unhide";

/**
 * The list and counts after a change, shown before the server answers. Saved and hidden exclude each other;
 * a listing leaves the tab it no longer belongs to.
 */
export function applyChange(tab: MatchTab, items: MatchCard[], counts: MatchCounts, id: string, change: MatchChange) {
  const card = items.find((item) => item.id === id);
  if (!card) return { items, counts };
  const next = { ...counts };
  let updated: MatchCard = card;
  let leaves = false;
  if (change === "save" && !card.saved) {
    next.saved += 1;
    if (card.hidden) next.hidden -= 1;
    updated = { ...card, saved: true, hidden: false };
    leaves = tab === "HIDDEN";
  }
  if (change === "unsave" && card.saved) {
    next.saved -= 1;
    updated = { ...card, saved: false };
    leaves = tab === "SAVED";
  }
  if (change === "hide" && !card.hidden) {
    next.hidden += 1;
    if (card.saved) next.saved -= 1;
    if (card.label) next.matches -= 1;
    updated = { ...card, hidden: true, saved: false };
    leaves = tab !== "HIDDEN";
  }
  if (change === "unhide" && card.hidden) {
    next.hidden -= 1;
    if (card.label) next.matches += 1;
    updated = { ...card, hidden: false };
    leaves = tab === "HIDDEN";
  }
  return {
    items: leaves ? items.filter((item) => item.id !== id) : items.map((item) => (item.id === id ? updated : item)),
    counts: next,
  };
}

export type ChecklistStep = { key: "cv" | "gmail" | "outreach"; title: string; detail: string; done: boolean; href: string | null };

/** Gmail as the checklist sees it: switched off, not connected, needing a reconnect, or connected. */
export type ChecklistGmail = "OFF" | "NOT_CONNECTED" | "RECONNECT" | "CONNECTED";

/** Getting started: a confirmed CV, a connected inbox, then the first outreach drafts. */
export function checklistSteps(state: { resumeConfirmed: boolean; drafts: number; gmail?: ChecklistGmail }, target = 3): ChecklistStep[] {
  const drafted = Math.min(state.drafts, target);
  const gmail = state.gmail ?? "OFF";
  const gmailDetail = {
    OFF: "Sending from Gmail isn't switched on yet.",
    NOT_CONNECTED: "Send the emails you approve from your own inbox.",
    RECONNECT: "Google asked to connect again.",
    CONNECTED: "Emails you approve go out from your inbox.",
  }[gmail];
  return [
    { key: "cv", title: "Confirm your CV", detail: state.resumeConfirmed ? "Matches use your confirmed details." : "Upload your CV and check what Lumio read.", done: state.resumeConfirmed, href: "/resume" },
    { key: "gmail", title: gmail === "RECONNECT" ? "Reconnect Gmail" : "Connect Gmail", detail: gmailDetail, done: gmail === "CONNECTED", href: gmail === "OFF" ? null : "/settings#inbox" },
    { key: "outreach", title: "Write your first outreach", detail: `${drafted} of ${target} drafts written`, done: drafted >= target, href: "/outreach" },
  ];
}
