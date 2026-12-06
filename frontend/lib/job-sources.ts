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
  if (source.policyStatus !== "APPROVED" || !source.termsReviewed) return "Approve the policy review below to sync it.";
  if (isSyncing(source)) return "A sync is running.";
  return null;
}

/** States that need an operator's attention. */
export const needsAttention = (state: SourceState) => state === "Failing" || state === "Degraded" || state === "Stale";
