import { api } from "./api-client.ts";
import type { Readiness, UserMetrics } from "./career-api.ts";
import { EMPTY_FILTERS, matchesQuery, type MatchPage } from "./matches-api.ts";

export const DASHBOARD_MATCHES = 5;

/**
 * The first few precomputed matches: the same roles, in the same order, as the top of Apply Jobs. Read from
 * what the background refresh stored, so the dashboard never scores every listing while the candidate waits.
 */
export const bestMatches = () =>
  api<MatchPage>(`/matches?${matchesQuery("MATCHES", EMPTY_FILTERS, "BEST", null, DASHBOARD_MATCHES)}`);

/** Every tracked application, whatever its stage. */
export function applicationCount(metrics: Pick<UserMetrics, "applicationsByStage">): number {
  return Object.values(metrics.applicationsByStage).reduce((total, count) => total + count, 0);
}

export type NextStep = { title: string; text: string; href: string; label: string };

/** The single most useful thing to do next. */
export function nextStep(readiness: Pick<Readiness, "confirmed">, applications: number): NextStep {
  if (!readiness.confirmed) {
    return { title: "Add your resume", text: "Confirm your resume details so jobs can be compared with your real skills.", href: "/resume", label: "Go to resume" };
  }
  if (applications === 0) {
    return { title: "Track your first application", text: "Open a role that fits and choose Track application.", href: "/jobs", label: "Browse jobs" };
  }
  return { title: "Keep your tracker current", text: "Update stages and set follow-up reminders.", href: "/applications", label: "Open applications" };
}
