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

/** States that need an operator's attention. */
export const needsAttention = (state: SourceState) => state === "Failing" || state === "Degraded" || state === "Stale";
