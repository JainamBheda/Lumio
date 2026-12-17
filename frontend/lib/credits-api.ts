import { api } from "./api-client.ts";

export type CreditKind = "GRANT" | "SPEND" | "REFUND" | "TOPUP" | "ADJUST";
export type CreditActivity = { at: string; delta: number; kind: CreditKind; reason: string };
/** `held` credits are set aside for drafts still being written; `available` is what new drafts can use. */
export type CreditSummary = { plan: string; balance: number; held: number; available: number; recent: CreditActivity[] };

export const getCredits = () => api<CreditSummary>("/credits/me");

export function creditCount(count: number): string {
  return `${count} ${count === 1 ? "credit" : "credits"}`;
}

export type CreditTone = "ok" | "low" | "empty";

/** How the balance should read: a low balance is flagged early so a batch doesn't stop halfway. */
export function creditStatus(summary: Pick<CreditSummary, "available">): { label: string; tone: CreditTone } {
  if (summary.available <= 0) return { label: "No credits left", tone: "empty" };
  return { label: `${creditCount(summary.available)} left`, tone: summary.available <= 3 ? "low" : "ok" };
}

export function planName(plan: string): string {
  if (plan === "FREE") return "Free plan";
  return `${plan.charAt(0)}${plan.slice(1).toLowerCase()} plan`;
}

export function activityAmount(activity: Pick<CreditActivity, "delta">): string {
  return activity.delta > 0 ? `+${activity.delta}` : `−${Math.abs(activity.delta)}`;
}

export type CreditState = { status: "idle" | "loading" | "ready" | "error"; summary: CreditSummary | null; error: string | null; loadedAt: number };

const INITIAL: CreditState = { status: "idle", summary: null, error: null, loadedAt: 0 };

/**
 * One shared copy of the balance, so the top bar, the sidebar and pages that spend credits show the same
 * figure and load it once. Pages call `refresh()` after anything that changes the balance.
 */
export function createCreditStore(load: () => Promise<CreditSummary> = getCredits, now: () => number = Date.now) {
  let state = INITIAL;
  let inflight: Promise<void> | null = null;
  // Bumped by reset(), so a load that started for an earlier account is never shown.
  let generation = 0;
  const listeners = new Set<() => void>();
  const set = (next: CreditState) => {
    state = next;
    listeners.forEach((listener) => listener());
  };
  return {
    subscribe(listener: () => void) {
      listeners.add(listener);
      return () => void listeners.delete(listener);
    },
    getSnapshot: () => state,
    getServerSnapshot: () => INITIAL,
    /** Reloads unless a load is already running, or the copy is newer than `maxAgeMs`. */
    refresh(maxAgeMs = 0): Promise<void> {
      if (inflight) return inflight;
      if (state.status === "ready" && now() - state.loadedAt < maxAgeMs) return Promise.resolve();
      const started = generation;
      set({ ...state, status: state.summary ? state.status : "loading" });
      const pending: Promise<void> = load()
        .then((summary) => { if (started === generation) set({ status: "ready", summary, error: null, loadedAt: now() }); })
        .catch((problem: unknown) => { if (started === generation) set({ ...state, status: state.summary ? "ready" : "error",
          error: problem instanceof Error ? problem.message : "Your credit balance is unavailable." }); })
        .finally(() => { if (inflight === pending) inflight = null; });
      inflight = pending;
      return pending;
    },
    /** Forgets the balance when a different account may sign in, so it is never shown to them. */
    reset() {
      generation += 1;
      inflight = null;
      set(INITIAL);
    },
  };
}

export const creditStore = createCreditStore();
