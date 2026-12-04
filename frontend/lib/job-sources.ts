import type { SourceHealth } from "./career-api.ts";

export type SourceState = "Disabled" | "Awaiting policy review" | "Policy rejected" | "Failing" | "Not synced yet" | "Healthy";

/** One headline state per source, most blocking first. */
export function sourceState(source: SourceHealth): SourceState {
  if (!source.enabled) return "Disabled";
  if (source.policyStatus === "REJECTED") return "Policy rejected";
  if (source.policyStatus !== "APPROVED") return "Awaiting policy review";
  if (source.lastError || source.lastRun?.status === "FAILED") return "Failing";
  return source.lastSuccessfulRunAt ? "Healthy" : "Not synced yet";
}
