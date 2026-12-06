import type { SupplyDay } from "./career-api.ts";

/** Health states in the order an operator should look at them, with their wording and tone. */
export const HEALTH_ORDER = [
  { key: "FAILING", label: "Failing", tone: "critical" },
  { key: "DEGRADED", label: "Degraded", tone: "warning" },
  { key: "STALE", label: "Stale", tone: "warning" },
  { key: "HEALTHY", label: "Healthy", tone: "good" },
  { key: "NEVER_RUN", label: "Not synced yet", tone: "neutral" },
  { key: "NOT_APPROVED", label: "Awaiting policy review", tone: "neutral" },
  { key: "PAUSED", label: "Disabled", tone: "neutral" },
] as const;

export type HealthTone = (typeof HEALTH_ORDER)[number]["tone"];

/** Non-zero health counts in reading order, and how many sources need attention. */
export function healthSummary(counts: Record<string, number>) {
  const rows = HEALTH_ORDER.map((state) => ({ ...state, count: counts[state.key] ?? 0 })).filter((row) => row.count > 0);
  const attention = rows.filter((row) => row.tone === "critical" || row.tone === "warning").reduce((sum, row) => sum + row.count, 0);
  return { rows, attention, total: rows.reduce((sum, row) => sum + row.count, 0) };
}

/** A round axis maximum at or above the largest value: 1, 2, 5, 10, 20, 50… (never zero). */
export function niceMax(value: number) {
  if (value <= 1) return 1;
  const power = 10 ** Math.floor(Math.log10(value));
  const step = [1, 2, 5, 10].find((factor) => factor * power >= value) ?? 10;
  return step * power;
}

const MONTHS = ["Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"];

/** "2026-12-06" as "6 Dec", without time zone shifts. */
export function dayLabel(date: string) {
  const [, month, day] = date.split("-").map(Number);
  return `${day} ${MONTHS[month - 1] ?? ""}`.trim();
}

/** Share of a whole as a whole-number percentage; 0 when the whole is empty. */
export const percent = (part: number, whole: number) => (whole > 0 ? Math.round((part / whole) * 100) : 0);

/** Totals over the charted days. */
export function dayTotals(days: SupplyDay[]) {
  return days.reduce(
    (sum, day) => ({
      added: sum.added + day.added,
      closed: sum.closed + day.closed,
      runsSucceeded: sum.runsSucceeded + day.runsSucceeded,
      runsFailed: sum.runsFailed + day.runsFailed,
    }),
    { added: 0, closed: 0, runsSucceeded: 0, runsFailed: 0 },
  );
}
