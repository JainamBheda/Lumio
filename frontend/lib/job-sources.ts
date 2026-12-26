import type { SourceHealth } from "./career-api.ts";

export type SourceState =
  | "Disabled"
  | "Awaiting policy review"
  | "Policy rejected"
  | "Failing"
  | "Degraded"
  | "Stale"
  | "Not synced yet"
  | "Healthy";

const byHealth: Record<string, SourceState> = {
  FAILING: "Failing",
  DEGRADED: "Degraded",
  STALE: "Stale",
  NEVER_RUN: "Not synced yet",
  HEALTHY: "Healthy",
};

/** One headline state per source, most blocking first. The server decides failing, degraded and stale. */
export function sourceState(source: SourceHealth): SourceState {
  if (!source.enabled) return "Disabled";
  if (source.policyStatus === "REJECTED") return "Policy rejected";
  if (source.policyStatus !== "APPROVED") return "Awaiting policy review";
  return byHealth[source.health] ?? (source.lastSuccessfulRunAt ? "Healthy" : "Not synced yet");
}

/** A sync of this source is under way (the server answers a sync request with a RUNNING run). */
export const isSyncing = (source: SourceHealth) =>
  source.lastRun?.status === "RUNNING" || source.lastRun?.status === "QUEUED";

/** Why "Sync now" is unavailable, or null when the source can be synced. */
export function syncBlocker(source: SourceHealth): string | null {
  if (!source.enabled) return "Enable the source to sync it.";
  if (source.policyStatus === "REJECTED") return "The policy review rejected this source.";
  if (source.policyStatus !== "APPROVED" || !source.termsReviewed) return "Approve this source to sync it.";
  if (isSyncing(source)) return "A sync is running.";
  return null;
}

/** States that need an operator's attention. */
export const needsAttention = (state: SourceState) => state === "Failing" || state === "Degraded" || state === "Stale";

/** What an operator does with a source, in the order they do it. */
export type SourceGroup = "APPROVAL" | "PROBLEM" | "WAITING" | "WORKING" | "OFF";

export const SOURCE_GROUPS: [SourceGroup, string][] = [
  ["APPROVAL", "Needs approval"], ["PROBLEM", "Has a problem"], ["WAITING", "First sync to come"], ["WORKING", "Working"], ["OFF", "Off"],
];

export function sourceGroup(source: SourceHealth): SourceGroup {
  const state = sourceState(source);
  if (state === "Disabled" || state === "Policy rejected") return "OFF";
  if (state === "Awaiting policy review") return "APPROVAL";
  if (needsAttention(state)) return "PROBLEM";
  return state === "Healthy" ? "WORKING" : "WAITING";
}

export function groupCounts(sources: SourceHealth[]): Record<SourceGroup, number> {
  const counts: Record<SourceGroup, number> = { APPROVAL: 0, PROBLEM: 0, WAITING: 0, WORKING: 0, OFF: 0 };
  for (const source of sources) counts[sourceGroup(source)] += 1;
  return counts;
}

export type SourceFilter = { group: SourceGroup | "ALL"; provider: string; query: string };

/** The sources a filter keeps, by employer name. `query` looks in the name and the board. */
export function filterSources(sources: SourceHealth[], filter: SourceFilter): SourceHealth[] {
  const words = filter.query.trim().toLowerCase();
  return sources
    .filter((source) => (filter.group === "ALL" || sourceGroup(source) === filter.group)
      && (!filter.provider || source.provider === filter.provider)
      && (!words || `${source.company} ${source.boardId}`.toLowerCase().includes(words)))
    .sort((a, b) => a.company.localeCompare(b.company));
}

/** The fewest characters a review note may have; the server checks it too. */
export const REVIEW_NOTE_MIN = 20;
