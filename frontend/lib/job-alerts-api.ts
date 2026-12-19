import { api, ApiError } from "./api-client.ts";

export type AlertFrequency = "OFF" | "DAILY" | "WEEKLY";

/**
 * New matches by email. `available` is false until alerts are switched on for this server; `addressProven` is whether
 * the account's address has been confirmed, without which they can't be turned on.
 */
export type JobAlertSettings = {
  available: boolean; frequency: AlertFrequency; addressProven: boolean; hasSkills: boolean;
  nextAt: string | null; lastSentAt: string | null;
};

export const ALERT_CHOICES: [AlertFrequency, string][] = [
  ["OFF", "Off"],
  ["DAILY", "Every morning"],
  ["WEEKLY", "Every Monday morning"],
];

export const getJobAlerts = () => api<JobAlertSettings>("/job-alerts");
export const chooseJobAlerts = (frequency: AlertFrequency) =>
  api<JobAlertSettings>("/job-alerts", { method: "PUT", body: JSON.stringify({ frequency }) });

/** Turns alerts off with the link from an email, signed in or not. False when the link isn't a genuine one. */
export async function stopJobAlerts(token: string): Promise<boolean> {
  try {
    await api<void>(`/job-alerts/one-click?t=${encodeURIComponent(token)}`, { method: "POST" });
    return true;
  } catch (problem) {
    if (problem instanceof ApiError && problem.status === 400) return false;
    throw problem;
  }
}

/** When the next email comes, in the reader's own time; `format` is set by tests. */
export function alertStateText(settings: JobAlertSettings, format: (iso: string) => string = (iso) =>
  new Date(iso).toLocaleString(undefined, { weekday: "long", day: "numeric", month: "long", hour: "numeric", minute: "2-digit" })): string {
  if (settings.frequency === "OFF" || !settings.nextAt) return "";
  return `Next check: ${format(settings.nextAt)}. You get an email only if there are new matches.`;
}
