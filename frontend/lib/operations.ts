import type { BoardSearchRun, CodeCount, OutreachOperations } from "./career-api.ts";

/** Systems a board search can look for, in display order. Feeds and careers pages aren't boards to discover. */
export const BOARD_SEARCH_PROVIDERS = [
  "GREENHOUSE", "LEVER", "ASHBY", "SMARTRECRUITERS", "WORKABLE", "RECRUITEE", "PERSONIO", "WORKDAY",
] as const;

export const runActive = (run: Pick<BoardSearchRun, "status">) => run.status === "QUEUED" || run.status === "RUNNING";

const plural = (count: number, word: string) => `${count} ${word}${count === 1 ? "" : "s"}`;

/** "4 index records read · 3 boards found · 3 checked · 1 source added · 0 disabled", or the wait state. */
export function runSummary(run: BoardSearchRun): string {
  if (run.status === "QUEUED") return "Waiting to start.";
  return [
    `${plural(run.urlsRead, "index record")} read`,
    `${plural(run.boardsFound, "board")} found`,
    `${run.boardsChecked} checked`,
    `${plural(run.sourcesAdded, "source")} added`,
    ...(run.revalidate ? [`${run.sourcesDisabled} disabled`] : []),
  ].join(" · ");
}

const OUTCOMES: Record<string, string> = {
  ADDED: "Added as a pending source",
  EXISTS: "Already a source",
  NO_INDIA: "No roles in India",
  EMPTY: "No open roles",
  FAILED: "Couldn't be read",
};
export const checkOutcomeText = (outcome: string) => OUTCOMES[outcome] ?? outcome;

/** 850 → "850 ms", 4200 → "4.2 s", 95000 → "1.6 min", 7200000 → "2 h". */
export function durationText(ms: number): string {
  if (ms < 1000) return `${Math.round(ms)} ms`;
  if (ms < 60_000) return `${(ms / 1000).toFixed(1)} s`;
  if (ms < 3_600_000) return `${(ms / 60_000).toFixed(1)} min`;
  return `${(ms / 3_600_000).toFixed(1).replace(/\.0$/, "")} h`;
}

/** AI cost is estimated in US dollars from the provider's list prices. */
export function usdText(value: number | null): string {
  if (value === null) return "–";
  if (value === 0) return "$0";
  return value < 0.01 ? `$${value.toFixed(4)}` : `$${value.toFixed(2)}`;
}

export const countText = (value: number | null) => (value === null ? "–" : value.toLocaleString("en-IN"));

/** Map counts as [label, count] pairs, largest first, with readable labels. */
export function sortedCounts(counts: Record<string, number>, labels: Record<string, string> = {}): [string, number][] {
  return Object.entries(counts)
    .sort(([a, x], [b, y]) => y - x || a.localeCompare(b))
    .map(([key, count]) => [labels[key] ?? readable(key), count]);
}

export const readable = (code: string) => {
  const text = code.replaceAll("_", " ").toLowerCase();
  return text.charAt(0).toUpperCase() + text.slice(1);
};

export const total = (counts: Record<string, number> | CodeCount[]) =>
  Array.isArray(counts) ? counts.reduce((sum, item) => sum + item.count, 0) : Object.values(counts).reduce((sum, n) => sum + n, 0);

/** Share of styled drafts that reached ready, among those that finished one way or another. */
export function readyShare(drafts: Record<string, number>): number | null {
  const ready = (drafts.READY ?? 0) + (drafts.SENDING ?? 0) + (drafts.SENT ?? 0);
  const settled = ready + (drafts.NEEDS_USER ?? 0) + (drafts.FAILED ?? 0);
  return settled === 0 ? null : ready / settled;
}

/** Headline tiles for the operations panel. */
export function headline(ops: OutreachOperations): { label: string; value: string; note?: string }[] {
  const share = readyShare(ops.drafting.drafts);
  return [
    { label: "Contact searches", value: countText(ops.contacts.runs), note: `${ops.contacts.found} found a contact` },
    { label: "Drafts requested", value: countText(total(ops.drafting.drafts)), note: share === null ? undefined : `${Math.round(share * 100)}% reached ready` },
    { label: "Time to ready (median)", value: ops.drafting.timedDrafts ? durationText(ops.drafting.readyP50Ms) : "–", note: ops.drafting.timedDrafts ? `95th percentile ${durationText(ops.drafting.readyP95Ms)}` : undefined },
    { label: "AI cost per ready draft", value: usdText(ops.ai.costPerReadyDraft), note: ops.ai.tokensPerCall === null ? undefined : `${countText(ops.ai.tokensPerCall)} tokens per call` },
    { label: "Credits spent", value: countText(ops.credits.spent), note: `${ops.credits.refunded} handed back · ${ops.credits.heldNow} held now` },
    { label: "Emails sent", value: countText(ops.drafting.sends.SENT ?? 0), note: plural(total(ops.drafting.sendErrors), "send problem") },
  ];
}
