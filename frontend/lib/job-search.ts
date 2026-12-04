import type { Job, JobFilters } from "./career-api.ts";

const STALE_AFTER_DAYS = 7;
const DAY = 24 * 60 * 60 * 1000;
const NOT_A_FILTER = new Set(["page", "size", "sort"]);

export const activeFilterCount = (filters: JobFilters) =>
  Object.entries(filters).filter(([key, value]) => !NOT_A_FILTER.has(key) && value !== undefined && value !== "").length;

export const pageCount = (total: number, size: number) => Math.max(1, Math.ceil(total / Math.max(1, size)));

/** How far a candidate can rely on a listing still being open. */
export function freshness(job: Pick<Job, "status" | "source" | "lastVerifiedAt">, now = Date.now()) {
  if (job.status === "CLOSED") return { label: "Closed", reliable: false };
  if (job.source === "USER_SUBMITTED") return { label: "Added by you, not verified", reliable: false };
  const days = Math.floor((now - new Date(job.lastVerifiedAt).getTime()) / DAY);
  if (days > STALE_AFTER_DAYS) return { label: `Status unconfirmed: last checked ${days} days ago`, reliable: false };
  return { label: days <= 0 ? "Checked today" : `Checked ${days} day${days === 1 ? "" : "s"} ago`, reliable: true };
}
