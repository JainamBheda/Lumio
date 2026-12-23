import type { Job, JobFilters } from "./career-api.ts";

const STALE_AFTER_DAYS = 7;
const DAY = 24 * 60 * 60 * 1000;
const NOT_A_FILTER = new Set(["page", "size", "sort"]);

export const activeFilterCount = (filters: JobFilters) =>
  Object.entries(filters).filter(([key, value]) => !NOT_A_FILTER.has(key) && value !== undefined && value !== "").length;

export const pageCount = (total: number, size: number) => Math.max(1, Math.ceil(total / Math.max(1, size)));

const SOURCE_LABELS: Record<string, string> = {
  GREENHOUSE: "Greenhouse",
  LEVER: "Lever",
  ASHBY: "Ashby",
  SMARTRECRUITERS: "SmartRecruiters",
  WORKABLE: "Workable",
  RECRUITEE: "Recruitee",
  PERSONIO: "Personio",
  WORKDAY: "Workday",
  KEKA: "Keka",
  ZOHO_RECRUIT: "Zoho Recruit",
  ORACLE: "Oracle Recruiting",
  JOBICY: "Jobicy",
  REMOTE_OK: "Remote OK",
  ADZUNA: "Adzuna",
  JOOBLE: "Jooble",
  CAREERS_PAGE: "Company careers page",
  USER_SUBMITTED: "Added by you",
};

/** Multi-employer feeds, and how each must be credited next to its listings. */
const FEED_CREDITS: Record<string, string> = {
  JOBICY: "via Jobicy",
  REMOTE_OK: "via Remote OK",
  ADZUNA: "Jobs by Adzuna",
  JOOBLE: "via Jooble",
};

export const sourceLabel = (source: string) => SOURCE_LABELS[source] ?? source.toLowerCase();

/** Whether the listing came from a multi-employer feed rather than the employer's own board. */
export const isFeed = (source: string) => source in FEED_CREDITS;

/** Search filter choices, in display order. */
export const sourceOptions: [string, string][] = Object.entries(SOURCE_LABELS);

/**
 * Job feeds list other employers' roles. Their terms require naming the feed and
 * linking to its listing (a followed link, so no rel="nofollow").
 */
export function attribution(job: Pick<Job, "source" | "sourceUrl">) {
  const feed = isFeed(job.source);
  return {
    credit: feed ? FEED_CREDITS[job.source] : job.source === "USER_SUBMITTED" ? "your link" : sourceLabel(job.source),
    linkLabel: feed ? `View on ${sourceLabel(job.source)}` : "View original listing",
    href: job.sourceUrl,
  };
}

/** How far a candidate can rely on a listing still being open. */
export function freshness(job: Pick<Job, "status" | "source" | "lastVerifiedAt">, now = Date.now()) {
  if (job.status === "CLOSED") return { label: "Closed", reliable: false };
  if (job.source === "USER_SUBMITTED") return { label: "Added by you, not verified", reliable: false };
  const days = Math.floor((now - new Date(job.lastVerifiedAt).getTime()) / DAY);
  if (days > STALE_AFTER_DAYS) return { label: `Status unconfirmed: last checked ${days} days ago`, reliable: false };
  return { label: days <= 0 ? "Checked today" : `Checked ${days} day${days === 1 ? "" : "s"} ago`, reliable: true };
}
