import { api } from "./api-client.ts";

export type MatchTab = "MATCHES" | "SAVED" | "HIDDEN";
export type MatchSort = "BEST" | "RECENT";
export type MatchLabel = "STRONG" | "GOOD" | "FAIR";
export type JobLevel = "INTERN" | "ENTRY" | "JUNIOR" | "MID" | "SENIOR";

/**
 * The level filter. Empty leaves it to the server: in Matches a student or fresher sees fresher-friendly roles and
 * everyone else sees every level. FRESHER and ANY ask for one or the other.
 */
export type LevelChoice = "" | "FRESHER" | "ANY" | JobLevel;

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
  /** Matches leaves this listing out at the moment because only fresher-friendly ones are shown. */
  aboveLevel: boolean;
};
export type MatchCounts = { matches: number; saved: number; hidden: number };
/**
 * `defaultLevel` is what Matches shows when no level is chosen; `aboveLevel` counts the matches that leaves out.
 * `unknownTitles` are target titles Lumio can't tie to a kind of work, usually a slip in typing.
 */
export type MatchStatus = {
  hasSkills: boolean; hasTargetTitles: boolean; scoreVersion: string; defaultLevel: "FRESHER" | "ANY"; aboveLevel: number;
  unknownTitles?: string[];
  /** Newer listings are being added in the background; asking again in a few seconds shows them. */
  updating?: boolean;
};
export type MatchPage = { items: MatchCard[]; nextCursor: string | null; counts: MatchCounts; status: MatchStatus };

/** `email` WITH_EMAIL keeps only listings whose employer has a hiring address Lumio can draft to. */
export type MatchFilters = {
  role: string; location: string; workMode: "" | "ONSITE" | "HYBRID" | "REMOTE"; posted: "" | "1" | "7" | "30"; level: LevelChoice;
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
/** The best matches in one page (the most the server returns at once), for choosing which to apply to. */
export const getTopMatches = () => api<MatchPage>(`/matches?${matchesQuery("MATCHES", EMPTY_FILTERS, "BEST", null, 50)}`);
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

/** "Any level" widens the list, so it doesn't count as a filter. */
export const activeFilters = (filters: MatchFilters) =>
  Object.values(filters).filter((value) => value.trim() !== "" && value !== "ANY").length;

/** No filters, keeping "Any level" if that is what the candidate asked to see. */
export const clearedFilters = (filters: MatchFilters): MatchFilters => ({ ...EMPTY_FILTERS, level: filters.level === "ANY" ? "ANY" : "" });

const LABELS: Record<MatchLabel, string> = { STRONG: "Strong match", GOOD: "Good match", FAIR: "Fair match" };
export const labelText = (label: MatchLabel | null) => (label ? LABELS[label] : "Below your match range");

const LEVELS: Record<JobLevel, string> = { INTERN: "Internship", ENTRY: "Entry level", JUNIOR: "Junior", MID: "Mid level", SENIOR: "Senior" };
export const levelText = (level: JobLevel | null) => (level ? LEVELS[level] : null);

/**
 * Choices for the level filter. Where fresher-friendly is the default, that is the empty choice and "Any" is asked
 * for; everywhere else it is the other way round, so the list never offers the same thing twice.
 */
export function levelOptions(tab: MatchTab, status: Pick<MatchStatus, "defaultLevel"> | null): [LevelChoice, string][] {
  const levels = Object.entries(LEVELS) as [JobLevel, string][];
  return fresherByDefault(tab, status) ? [["", "Fresher-friendly"], ["ANY", "Any"], ...levels]
    : [["", "Any"], ["FRESHER", "Fresher-friendly"], ...levels];
}

/** The option to show as selected for a choice that may have been made on another tab. */
export function selectedLevel(level: LevelChoice, tab: MatchTab, status: Pick<MatchStatus, "defaultLevel"> | null): LevelChoice {
  return level === (fresherByDefault(tab, status) ? "FRESHER" : "ANY") ? "" : level;
}

const fresherByDefault = (tab: MatchTab, status: Pick<MatchStatus, "defaultLevel"> | null) =>
  tab === "MATCHES" && status?.defaultLevel === "FRESHER";

/** What Matches says about the level it is using, or null when there is nothing to explain. */
export function levelNotice(tab: MatchTab, level: LevelChoice, status: Pick<MatchStatus, "defaultLevel" | "aboveLevel"> | null):
  { text: string; action: string; level: LevelChoice } | null {
  if (!fresherByDefault(tab, status)) return null;
  if (level === "ANY") {
    return { text: "Showing every level, including roles that ask for more experience.", action: "Show fresher-friendly only", level: "" };
  }
  const left = status?.aboveLevel ?? 0;
  if (level !== "" || left === 0) return null;
  return {
    text: `Showing fresher-friendly roles. ${left} more ${left === 1 ? "match is" : "matches are"} for people with more experience.`,
    action: "Show every level", level: "ANY",
  };
}

const MODES: Record<string, string> = { ONSITE: "On-site", HYBRID: "Hybrid", REMOTE: "Remote" };
const TYPES: Record<string, string> = { FULL_TIME: "Full time", PART_TIME: "Part time", INTERNSHIP: "Internship", CONTRACT: "Contract" };

/** Location, work mode, type and level, leaving out whatever the listing doesn't say or repeats. */
export function metaLine(card: Pick<MatchCard, "location" | "workMode" | "employmentType" | "level">): string {
  const type = TYPES[card.employmentType];
  const level = levelText(card.level);
  return [card.location, MODES[card.workMode], type, level === type ? null : level].filter(Boolean).join(" · ");
}

/** What to tell a candidate whose target titles Lumio doesn't know, or null when it knows them. */
export function unknownTitlesNotice(titles: string[] | undefined): { title: string; description: string } | null {
  if (!titles?.length) return null;
  const named = titles.slice(0, 3).map((title) => `“${title}”`).join(", ");
  return {
    title: `Pentalamp doesn’t recognise ${named}`,
    description: `Check the spelling of ${titles.length === 1 ? "this job title" : "these job titles"}, or pick a common one such as Software Engineer or Data Analyst.`,
  };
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

/** The fit in a few words: skills the candidate has, then how the experience asked compares. */
export function fitLine({ signals }: Pick<MatchCard, "signals">): string {
  const { skills, experience } = signals;
  const min = experience.askedMinYears;
  const asks = min === null ? "asks for more experience" : `asks for ${min}+ years`;
  const text = {
    MEETS: "experience fits", CLOSE: `${asks}, you're close`, BELOW: asks, ABOVE: "asks for less experience than you have", UNKNOWN: "",
  }[experience.fit];
  const held = skills.fit === "UNKNOWN" || skills.total === 0 ? "" : `${skills.matched} of ${skills.total} skills`;
  const line = [held, text].filter(Boolean).join(" · ");
  return line.replace(/^./, (letter) => letter.toUpperCase());
}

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
    if (card.label && !card.aboveLevel) next.matches -= 1;
    updated = { ...card, hidden: true, saved: false };
    leaves = tab !== "HIDDEN";
  }
  if (change === "unhide" && card.hidden) {
    next.hidden -= 1;
    if (card.label && !card.aboveLevel) next.matches += 1;
    updated = { ...card, hidden: false };
    leaves = tab === "HIDDEN";
  }
  return {
    items: leaves ? items.filter((item) => item.id !== id) : items.map((item) => (item.id === id ? updated : item)),
    counts: next,
  };
}

/** How many of the best matches the getting-started step applies to: the free plan's credits. */
export const TOP_MATCHES = 15;

export type ChecklistStep = {
  key: "cv" | "gmail" | "apply"; number: number; title: string; detail: string; done: boolean; href: string | null;
};

/** Gmail as the checklist sees it: switched off, not connected, needing a reconnect, or connected. */
export type ChecklistGmail = "OFF" | "NOT_CONNECTED" | "RECONNECT" | "CONNECTED";

/**
 * Getting started: add a CV, connect Gmail, then apply to the best matches with the free credits. `applied` counts
 * the jobs that have an application email (any that didn't fail).
 */
export function checklistSteps(state: { resumeConfirmed: boolean; applied: number; gmail?: ChecklistGmail }, target = TOP_MATCHES): ChecklistStep[] {
  const applied = Math.min(state.applied, target);
  const gmail = state.gmail ?? "OFF";
  const gmailDetail = {
    OFF: "Sending from Gmail isn't switched on yet.",
    NOT_CONNECTED: "Send the emails you approve from your own inbox.",
    RECONNECT: "Google asked to connect again.",
    CONNECTED: "Emails you approve go out from your inbox.",
  }[gmail];
  const applyDetail = applied >= target ? `${target} of ${target} emails drafted. Review and send them in Outreach.`
    : applied > 0 ? `${applied} of ${target} emails drafted. You review each one before it's sent.`
    : "Pentalamp drafts an email for each with your free credits. You review each one before it's sent.";
  return [
    { key: "cv", number: 1, title: "Add your CV", detail: state.resumeConfirmed ? "Matches use the details you confirmed." : "Upload your CV and confirm what Pentalamp read.", done: state.resumeConfirmed, href: "/resume" },
    { key: "gmail", number: 2, title: gmail === "RECONNECT" ? "Reconnect your Gmail" : "Connect your Gmail", detail: gmailDetail, done: gmail === "CONNECTED", href: gmail === "OFF" ? null : "/settings#inbox" },
    { key: "apply", number: 3, title: `Apply to your top ${target} matches`, detail: applyDetail, done: applied >= target, href: "/outreach" },
  ];
}

/**
 * The matches to apply to, best first: open listings in Matches without an application email yet, those whose
 * employer has a known hiring address before the rest, so the credits go where an email can be sent.
 */
export function topMatchesToApply(
  cards: Pick<MatchCard, "id" | "status" | "hidden" | "label" | "hasContact">[], applied: ReadonlySet<string>, limit: number,
): string[] {
  const open = cards.filter((card) => card.status === "ACTIVE" && !card.hidden && card.label !== null && !applied.has(card.id));
  return [...open.filter((card) => card.hasContact), ...open.filter((card) => !card.hasContact)]
    .slice(0, Math.max(0, limit)).map((card) => card.id);
}
