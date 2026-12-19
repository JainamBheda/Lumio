import type { OutreachDraft } from "./outreach-api.ts";
import { beingWritten } from "./outreach-store.ts";

export type StepState = "waiting" | "active" | "done";
export type WritingStep = { key: "write" | "address"; label: string; state: StepState };

/**
 * The two things Lumio does for an email, as they really stand. A template is written before the address search ends,
 * the model writes after it, so either can be done first. `live` is text still arriving from the model.
 */
export function writingSteps(draft: Pick<OutreachDraft, "status" | "company" | "content">, live?: string): WritingStep[] {
  const drafting = draft.status === "DRAFTING";
  const write: StepState = drafting || live ? "active" : draft.content ? "done" : "waiting";
  const address: StepState = drafting ? "done" : draft.status === "FINDING_CONTACT" ? "active" : "waiting";
  return [
    { key: "write", label: write === "done" ? "Email written" : "Write your email", state: write },
    { key: "address", label: address === "done" ? "Address search finished" : `Find the published hiring address at ${draft.company}`, state: address },
  ];
}

export type GroupProgress = { total: number; done: number; needYou: number; percent: number; current: string | null };

/** How far a group of emails has come, or null when there is no group to follow. */
export function groupProgress(drafts: OutreachDraft[], watched: readonly string[]): GroupProgress | null {
  const ids = new Set(watched);
  const group = drafts.filter((draft) => ids.has(draft.id));
  if (group.length < 2) return null;
  const done = group.filter((draft) => !beingWritten(draft)).length;
  const active = group.find((draft) => draft.status === "FINDING_CONTACT" || draft.status === "DRAFTING");
  return {
    total: group.length, done, needYou: group.filter((draft) => draft.status === "NEEDS_USER" || draft.status === "FAILED").length,
    percent: Math.round((done / group.length) * 100), current: active ? `${active.jobTitle} at ${active.company}` : null,
  };
}

export function groupText(progress: GroupProgress): string {
  const { total, done, needYou } = progress;
  if (done < total) return `Writing your emails: ${done} of ${total} done`;
  if (needYou === 0) return `All ${total} emails are ready to read`;
  const ready = total - needYou;
  return `${total} emails finished: ${ready} ready, ${needYou} ${needYou === 1 ? "needs" : "need"} you`;
}

/** Characters per second at least, and the longest a whole text may take to appear. */
const SLOWEST = 220;
export const TYPING_MS = 1400;

/**
 * How many characters to show after another `elapsedMs`, given `shown` of `total`. A longer text is typed faster, so it
 * is never on its way for more than {@link TYPING_MS}, and text from the model is never held back.
 */
export function typedCount(shown: number, total: number, elapsedMs: number): number {
  if (shown >= total) return total;
  const perMs = Math.max(SLOWEST / 1000, total / TYPING_MS);
  return Math.min(total, shown + Math.max(1, Math.ceil(perMs * Math.max(0, elapsedMs))));
}

/** Things worth knowing while an email is written. Each is something Lumio really does or the candidate can do. */
export const WRITING_TIPS = [
  "Nothing is sent until you've read the email and clicked Send.",
  "A line on why this company interests you makes it yours. Add one when the email is ready.",
  "Don't like how it reads? You can rewrite it in another style.",
  "Check the greeting and the job title before you send it.",
  "Know someone at a company you like? Ask for a referral under “Write something else”.",
  "No answer after a few days? You can write a short follow-up here.",
] as const;

export const nextTip = (index: number) => (index + 1) % WRITING_TIPS.length;
