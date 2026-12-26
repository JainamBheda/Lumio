import { api } from "./api-client.ts";
import { apiBaseUrl } from "./auth-api.ts";

export type EmailStyleId = "GAP_PROOF" | "STRAIGHT_PITCH" | "FIELD_NOTE" | "THREE_WINS" | "FOUR_LINES";
export type DraftStatus =
  | "QUEUED" | "FINDING_CONTACT" | "DRAFTING" | "READY" | "NEEDS_USER" | "FAILED" | "SENDING" | "SENT" | "CLOSED";
export type DraftGroup = "IN_PROGRESS" | "READY" | "NEEDS_YOU" | "SENT" | "CLOSED";
export type RecipientSource = "JOB_POSTING" | "COMPANY_SITE" | "OPERATOR" | "CANDIDATE";

/** Who a styled email goes to. `confidence` is Lumio's estimate (0–1), null for an address the candidate added. */
export type Recipient = {
  email: string; name: string | null; role: string | null; source: RecipientSource; sourceUrl: string | null;
  confidence: number | null;
};

/**
 * A draft. Styled emails (`style` set) move through `status`; `footer` is the text Lumio adds below the email when it
 * is sent, and can't be edited. Drafts written on request (cover letter, note…) have no style and are always READY.
 * `sentVia` says whether Lumio sent it through Gmail or the candidate marked it sent from their own mail app.
 * `attachCv` says the candidate's CV goes with it from Gmail; `cvFilename` is the file that did. A follow-up names the
 * email it follows up (`followUpTo`). A sent email says from when the next follow-up may be written (`followUpFrom`,
 * null when none may) and when the candidate said the employer answered (`repliedAt`).
 */
export type OutreachDraft = {
  id: string; jobId: string; jobTitle: string; company: string; draftType: string; style: EmailStyleId | null;
  status: DraftStatus; group: DraftGroup; subject: string | null; content: string; footer: string | null;
  recipient: Recipient | null; generator: "AI" | "TEMPLATE"; version: number; createdAt: string; updatedAt: string;
  aiModel: string; promptVersion: string; notice: string | null; errorCode: string | null; freeRewritesLeft: number;
  readyAt: string | null; sentAt: string | null; sentVia: "GMAIL" | "MANUAL" | null; bouncedAt: string | null;
  attachCv: boolean; cvFilename: string | null; followUpTo: string | null; followUpNumber: number | null;
  followUpsSent: number; followUpFrom: string | null; repliedAt: string | null;
};

/** The CV on file; `tooLarge` means Lumio can't attach it. */
export type CvFile = { filename: string; tooLarge: boolean };

/** The candidate's send queue. `gmail` OFF means sending isn't switched on for this Lumio. */
export type GmailState = "OFF" | "NOT_CONNECTED" | "RECONNECT" | "CONNECTED";
export type SendQueue = {
  gmail: GmailState; fromAddress: string | null; queued: number; sentToday: number; dailyLimit: number; paused: boolean;
  pauseCode: string | null; pauseText: string | null; nextAt: string | null; cv: CvFile | null;
};
export type SendSkipReason = "NOT_READY" | "OPTED_OUT" | "BOUNCED" | "RECIPIENT_LIMIT" | "CV_MISSING" | "CV_TOO_LARGE";
export type Sends = { queued: string[]; skipped: { draftId: string; reason: SendSkipReason }[]; queue: SendQueue };

export type SkipReason = "ALREADY_DRAFTED" | "NO_CREDITS" | "UNAVAILABLE";
/** A skipped ALREADY_DRAFTED listing names the email it already has in `draftId`. */
export type Batch = {
  batchId: string; queued: { jobId: string; draftId: string }[];
  skipped: { jobId: string; reason: SkipReason; draftId?: string | null }[];
};
/** A listing the candidate already has a styled email for. */
export type DraftedJob = { jobId: string; draftId: string; status: DraftStatus };
export type StyleInfo = { id: EmailStyleId; label: string; minWords: number; maxWords: number };
export type Styles = { chosen: EmailStyleId | null; styles: StyleInfo[] };

/** Lumio's own description of each style, shown in the picker. */
export const STYLE_COPY: Record<EmailStyleId, { label: string; summary: string; example: string }> = {
  GAP_PROOF: {
    label: "Gap & proof",
    summary: "Names one thing the listing needs and answers it with your work, then says why you and why this role.",
    example: "Your listing asks for Java and SQL. At my internship, I cut report time by 30%…",
  },
  STRAIGHT_PITCH: {
    label: "Straight pitch",
    summary: "Says plainly who you are, why to hire you, where you used the skills they ask for, and why the role fits.",
    example: "I'm writing to apply for the Data Analyst role. I'm a B.Sc graduate…",
  },
  FIELD_NOTE: {
    label: "Field note",
    summary: "Opens with something the listing says about the team, then what you did that matches and why you could help.",
    example: "Your listing says: “We run diagnostic labs in small towns.” That caught my attention…",
  },
  THREE_WINS: {
    label: "Three wins",
    summary: "A short opening, three results as bullet points, then why they suit this role.",
    example: "Three things I'd bring:\n- …\n- …\n- …",
  },
  FOUR_LINES: {
    label: "Four lines",
    summary: "The short one: the role, who you are, your strongest result, the skills that fit, a short ask.",
    example: "I'd like to apply for the Graduate Trainee role. I'm a BCA graduate…",
  },
};

export const STYLE_ORDER: EmailStyleId[] = ["GAP_PROOF", "STRAIGHT_PITCH", "FIELD_NOTE", "THREE_WINS", "FOUR_LINES"];

const json = (body: unknown) => JSON.stringify(body);

export const listDrafts = () => api<OutreachDraft[]>("/outreach/drafts");
/** Starts looking for the employers' published addresses while a style is chosen. Nothing is drafted or charged. */
export const prepareDrafts = (jobIds: string[]) => api<void>("/outreach/prepare", { method: "POST", body: json({ jobIds }) });
export const queueDrafts = (jobIds: string[], style: EmailStyleId, useAi: boolean, consent: boolean) =>
  api<Batch>("/outreach/batches", { method: "POST", body: json({ jobIds, style, useAi, consent }) });
export const getDraftedJobs = () => api<DraftedJob[]>("/outreach/drafted-jobs");
export const saveDraftText = (id: string, content: string, subject: string | null) =>
  api<OutreachDraft>(`/outreach/drafts/${encodeURIComponent(id)}`, { method: "PUT", body: json({ content, subject }) });
export const setRecipient = (id: string, email: string, name: string) =>
  api<OutreachDraft>(`/outreach/drafts/${encodeURIComponent(id)}/recipient`, {
    method: "PUT", body: json({ email: email.trim(), name: name.trim() || null }),
  });
export const rewriteDraft = (id: string, style: EmailStyleId | null, useAi: boolean, consent: boolean) =>
  api<OutreachDraft>(`/outreach/drafts/${encodeURIComponent(id)}/rewrite`, { method: "POST", body: json({ style, useAi, consent }) });
export const retryDraft = (id: string) => api<OutreachDraft>(`/outreach/drafts/${encodeURIComponent(id)}/retry`, { method: "POST" });
export const markDraftSent = (id: string) => api<OutreachDraft>(`/outreach/drafts/${encodeURIComponent(id)}/sent`, { method: "POST" });
export const closeDraft = (id: string) => api<OutreachDraft>(`/outreach/drafts/${encodeURIComponent(id)}/close`, { method: "POST" });
export const removeDraft = (id: string) => api<void>(`/outreach/drafts/${encodeURIComponent(id)}`, { method: "DELETE" });
/** Whether the candidate's CV goes with an email that hasn't been sent. */
export const attachCv = (id: string, attach: boolean) =>
  api<OutreachDraft>(`/outreach/drafts/${encodeURIComponent(id)}/cv`, { method: "PUT", body: json({ attach }) });
/** Writes the next follow-up to a sent email; it waits, ready, until the candidate sends it. */
export const writeFollowUp = (id: string) =>
  api<OutreachDraft>(`/outreach/drafts/${encodeURIComponent(id)}/follow-up`, { method: "POST" });
/** The candidate says whether the employer answered; Lumio can't read their mail. */
export const markReplied = (id: string, replied: boolean) =>
  api<OutreachDraft>(`/outreach/drafts/${encodeURIComponent(id)}/reply`, { method: "PUT", body: json({ replied }) });
export const getStyles = () => api<Styles>("/outreach/style");
export const saveStyle = (style: EmailStyleId) => api<Styles>("/outreach/style", { method: "PUT", body: json({ style }) });

/** Sending from the candidate's Gmail: only the drafts they chose, one at a time, spaced apart. */
export const getSendQueue = () => api<SendQueue>("/outreach/sends");
export const sendDrafts = (draftIds: string[]) => api<Sends>("/outreach/sends", { method: "POST", body: json({ draftIds }) });
export const resumeSending = () => api<SendQueue>("/outreach/sends/resume", { method: "POST" });
export const cancelSend = (id: string) =>
  api<OutreachDraft>(`/outreach/drafts/${encodeURIComponent(id)}/cancel-send`, { method: "POST" });
export const markBounced = (id: string) =>
  api<OutreachDraft>(`/outreach/drafts/${encodeURIComponent(id)}/bounced`, { method: "POST" });

export type DraftFilter = "ALL" | DraftGroup;
export const FILTERS: { filter: DraftFilter; label: string }[] = [
  { filter: "ALL", label: "All" },
  { filter: "READY", label: "Ready" },
  { filter: "NEEDS_YOU", label: "Needs you" },
  { filter: "IN_PROGRESS", label: "In progress" },
  { filter: "SENT", label: "Sent" },
  { filter: "CLOSED", label: "Closed" },
];

export function filterFromParam(value: string | null): DraftFilter {
  return FILTERS.some((entry) => entry.filter === value) ? (value as DraftFilter) : "ALL";
}

export function inFilter(draft: Pick<OutreachDraft, "group">, filter: DraftFilter): boolean {
  return filter === "ALL" || draft.group === filter;
}

export function filterCounts(drafts: Pick<OutreachDraft, "group">[]): Record<DraftFilter, number> {
  const counts: Record<DraftFilter, number> = { ALL: drafts.length, READY: 0, NEEDS_YOU: 0, IN_PROGRESS: 0, SENT: 0, CLOSED: 0 };
  for (const draft of drafts) counts[draft.group] += 1;
  return counts;
}

/** Puts a changed draft in the list (replacing an older copy, never a newer one), most recently changed first. */
export function upsertDraft(drafts: OutreachDraft[], draft: OutreachDraft): OutreachDraft[] {
  const existing = drafts.find((item) => item.id === draft.id);
  if (existing && Date.parse(existing.updatedAt) > Date.parse(draft.updatedAt)) return drafts;
  return [draft, ...drafts.filter((item) => item.id !== draft.id)]
    .sort((a, b) => Date.parse(b.updatedAt) - Date.parse(a.updatedAt));
}

/** A freshly loaded list, keeping any email that changed over the live stream while the list was on its way. */
export function mergeDrafts(current: OutreachDraft[], loaded: OutreachDraft[]): OutreachDraft[] {
  const known = new Map(current.map((draft) => [draft.id, draft]));
  return loaded.map((draft) => {
    const seen = known.get(draft.id);
    return seen && Date.parse(seen.updatedAt) > Date.parse(draft.updatedAt) ? seen : draft;
  });
}

/** Text the model has written so far, by draft. A reset clears it (the model is starting again). */
export function applyDelta(live: Record<string, string>, delta: { id: string; text: string; reset: boolean }) {
  if (delta.reset) {
    const next = { ...live };
    delete next[delta.id];
    return next;
  }
  return { ...live, [delta.id]: (live[delta.id] ?? "") + delta.text };
}

/** What a draft in progress is doing, in words. */
export function progressText(draft: Pick<OutreachDraft, "status" | "company">): string {
  switch (draft.status) {
    case "QUEUED": return "Waiting to start…";
    case "FINDING_CONTACT": return `Looking for a published hiring address at ${draft.company}…`;
    case "DRAFTING": return "Writing your email…";
    case "SENDING": return "Waiting to send from your Gmail…";
    default: return "";
  }
}

/** Where an address came from. Lumio never calls an address verified. */
export const SOURCE_TEXT: Record<RecipientSource, string> = {
  JOB_POSTING: "Published in the job listing",
  COMPANY_SITE: "Published on the employer's website",
  OPERATOR: "Checked by the Pentalamp team",
  CANDIDATE: "Added by you",
};

export function confidenceText(confidence: number | null): string | null {
  if (confidence === null || Number.isNaN(confidence)) return null;
  return `${Math.round(Math.max(0, Math.min(1, confidence)) * 100)}% confidence (an estimate, not a check that it works)`;
}

/** Why one listing's email wasn't queued, in words. */
export const SKIP_TEXT: Record<SkipReason, string> = {
  ALREADY_DRAFTED: "This job already has an email. Find it in Outreach.",
  NO_CREDITS: "You don't have a credit left for this email. Each email needs 1 credit.",
  UNAVAILABLE: "This listing is no longer available.",
};

/** The start of an email's text without its greeting, for a card that isn't open. */
export const emailPreview = (content: string) =>
  content.replace(/^(hi|hello|dear)\b[^\n]*\n+/i, "").replace(/\s+/g, " ").trim().slice(0, 240);

/** The Outreach page, opened at one email. */
export const outreachHref = (draftId: string) => `/outreach?draft=${encodeURIComponent(draftId)}`;

/**
 * What a job card offers for email: open the email the job already has, Auto Apply (draft one and open it in
 * Outreach), or nothing. `contact` says whether the employer's hiring address is already known.
 */
export type EmailOffer = { kind: "OPEN"; draftId: string } | { kind: "APPLY"; contact: boolean } | null;

/**
 * OPEN when the job already has an email (one that failed can be drafted again while the listing is open), APPLY when
 * the listing is open, otherwise nothing.
 */
export function emailOffer(card: { status: string; hasContact: boolean }, drafted: DraftedJob | undefined): EmailOffer {
  if (drafted && drafted.status !== "FAILED") return { kind: "OPEN", draftId: drafted.draftId };
  if (card.status === "ACTIVE") return { kind: "APPLY", contact: card.hasContact };
  return drafted ? { kind: "OPEN", draftId: drafted.draftId } : null;
}

/** Jobs that already have an application email in progress, ready or sent; a failed one can be drafted again. */
export function appliedJobs(drafted: Iterable<DraftedJob>): Set<string> {
  const jobs = new Set<string>();
  for (const entry of drafted) if (entry.status !== "FAILED") jobs.add(entry.jobId);
  return jobs;
}

const SKIP_REASON: Record<SkipReason, string> = {
  ALREADY_DRAFTED: "already have an email",
  NO_CREDITS: "no credits left",
  UNAVAILABLE: "no longer available",
};

/** "Drafting 12 emails. 3 skipped: no credits left." for a batch queued from Apply Jobs. */
export function batchSummary(batch: Pick<Batch, "queued" | "skipped">): string {
  const queued = batch.queued.length;
  const head = queued === 0 ? "No emails were queued." : `Drafting ${queued} ${queued === 1 ? "email" : "emails"}.`;
  if (batch.skipped.length === 0) return head;
  const reasons = [...new Set(batch.skipped.map((entry) => entry.reason))].map((reason) => SKIP_REASON[reason]).join("; ");
  return `${head} ${batch.skipped.length} skipped: ${reasons}.`;
}

/** The email drafted for one listing: the one just queued, or the one it already had. Throws with the reason otherwise. */
export function draftedEmail(batch: Pick<Batch, "queued" | "skipped">, jobId: string): string {
  const queued = batch.queued.find((entry) => entry.jobId === jobId);
  if (queued) return queued.draftId;
  const skipped = batch.skipped.find((entry) => entry.jobId === jobId);
  if (skipped?.reason === "ALREADY_DRAFTED" && skipped.draftId) return skipped.draftId;
  throw new Error(skipped ? SKIP_TEXT[skipped.reason] ?? "The email couldn't be queued." : "The email couldn't be queued.");
}

/**
 * The model's text so far, for showing while it writes. Lumio fills in the greeting itself, so the model's
 * placeholder for it is left out.
 */
export function livePreview(raw: string): { subject: string | null; body: string } {
  const text = raw.replace(/^\s*```\w*\n?/, "").replace(/\[\[GREETING\]\]\s*/g, "");
  const match = /^[*_#\s]{0,3}subject\s*:[*_\s]{0,3}(.*)(?:\n|$)/i.exec(text);
  if (!match) return { subject: null, body: text.trimStart() };
  return { subject: match[1].replace(/[*_\s]+$/, "") || null, body: text.slice(match[0].length).trimStart() };
}

/** Why a draft stopped, in words. Every case hands the credit back. */
export function failureText(code: string | null): string {
  switch (code) {
    case "LISTING_GONE": return "This listing is no longer available, so the email wasn't finished. Your credit is back.";
    case "TIMED_OUT":
    case "STALLED": return "Writing this email stopped before it finished. Your credit is back; try again.";
    default: return "This email couldn't be finished. Your credit is back; try again.";
  }
}

/** The badge for a draft's state. */
export function statusLabel(draft: Pick<OutreachDraft, "status"> & Partial<Pick<OutreachDraft, "sentVia" | "bouncedAt" | "repliedAt">>):
  { text: string; tone: "ready" | "attention" | "failed" | "progress" | "done" } {
  switch (draft.status) {
    case "READY": return { text: "Ready", tone: "ready" };
    case "NEEDS_USER": return { text: "Needs you", tone: "attention" };
    case "FAILED": return { text: "Didn't finish", tone: "failed" };
    case "SENDING": return { text: "Waiting to send", tone: "progress" };
    case "SENT":
      if (draft.bouncedAt) return { text: "Bounced", tone: "failed" };
      if (draft.repliedAt) return { text: "Answered", tone: "done" };
      return { text: draft.sentVia === "GMAIL" ? "Sent from Gmail" : "Marked as sent", tone: "done" };
    case "CLOSED": return { text: "Closed", tone: "done" };
    default: return { text: "In progress", tone: "progress" };
  }
}

/** Ready styled emails with an address: the ones "Send all ready" would send. */
export function sendable(drafts: OutreachDraft[]): OutreachDraft[] {
  return drafts.filter((draft) => draft.style !== null && draft.status === "READY" && draft.recipient !== null);
}

export const SEND_SKIP_TEXT: Record<SendSkipReason, string> = {
  NOT_READY: "no longer ready",
  OPTED_OUT: "the address opted out",
  BOUNCED: "you marked the address as bounced",
  RECIPIENT_LIMIT: "the address has had enough email this week",
  CV_MISSING: "you have no CV on file",
  CV_TOO_LARGE: "your CV file is too big to attach",
};

/** Why an email set to carry the CV can't go out yet, or null when nothing is in the way. */
export function cvProblem(draft: Pick<OutreachDraft, "attachCv">, cv: CvFile | null): string | null {
  if (!draft.attachCv) return null;
  if (!cv) return "You have no CV on file. Upload one, or turn this off to send without it.";
  if (cv.tooLarge) return "Your CV file is over 2.5 MB, too big to attach. Upload a smaller one, or turn this off to send without it.";
  return null;
}

/** Which of the emails about to be sent carry the CV, in one line. */
export function cvSummary(drafts: Pick<OutreachDraft, "attachCv">[], cv: CvFile | null): string {
  const carrying = drafts.filter((draft) => draft.attachCv).length;
  if (carrying === 0) return drafts.length === 1 ? "Your CV isn't attached to this email." : "Your CV isn't attached to any of them.";
  const which = carrying === drafts.length ? (carrying === 1 ? "this email" : `all ${carrying}`) : `${carrying} of ${drafts.length}`;
  const problem = cvProblem({ attachCv: true }, cv);
  if (problem || !cv) return `${which === "this email" ? "This email is" : `${which[0].toUpperCase()}${which.slice(1)} are`} set to carry your CV and will be held back: ${cv ? "the file is over 2.5 MB" : "you have no CV on file"}.`;
  return `Your CV (${cv.filename}) goes with ${which}.`;
}

/** Whether a sent email has waited long enough for a follow-up. */
export function followUpDue(draft: Pick<OutreachDraft, "followUpFrom">, now: Date = new Date()): boolean {
  return Boolean(draft.followUpFrom) && Date.parse(draft.followUpFrom ?? "") <= now.getTime();
}

/** Emails that can be followed up now first; otherwise the order stays. */
export function followUpsFirst(drafts: OutreachDraft[], now: Date = new Date()): OutreachDraft[] {
  return [...drafts.filter((draft) => followUpDue(draft, now)), ...drafts.filter((draft) => !followUpDue(draft, now))];
}

/** "Sending 3 emails from your Gmail. 1 held back: the address opted out." */
export function sendSummary(sends: Pick<Sends, "queued" | "skipped">): string {
  const queued = sends.queued.length;
  const head = queued === 0 ? "No emails were added to your send queue."
    : `Sending ${queued} ${queued === 1 ? "email" : "emails"} from your Gmail, one at a time.`;
  if (sends.skipped.length === 0) return head;
  const counts = new Map<SendSkipReason, number>();
  for (const skip of sends.skipped) counts.set(skip.reason, (counts.get(skip.reason) ?? 0) + 1);
  const parts = [...counts].map(([reason, count]) => `${count} ${SEND_SKIP_TEXT[reason]}`);
  return `${head} ${sends.skipped.length} held back: ${parts.join(", ")}.`;
}

/** One line about the queue: paused, waiting for the daily limit, or when the next email goes. */
export function queueText(queue: SendQueue, now: Date = new Date()): string | null {
  if (queue.paused) return queue.pauseText ?? "Sending is paused.";
  if (queue.queued === 0) return null;
  const waiting = `${queue.queued} ${queue.queued === 1 ? "email" : "emails"} waiting to send`;
  if (!queue.nextAt) return `${waiting}.`;
  const next = new Date(queue.nextAt);
  if (next.getTime() - now.getTime() < 60_000) return `${waiting}. The next one goes out in a moment.`;
  const time = next.toLocaleTimeString(undefined, { hour: "numeric", minute: "2-digit" });
  const sameDay = next.toDateString() === now.toDateString();
  if (queue.sentToday >= queue.dailyLimit) {
    return `${waiting}. You've reached ${queue.dailyLimit} emails in 24 hours; the next one goes out ${sameDay ? "at" : "tomorrow at"} ${time}.`;
  }
  return `${waiting}. The next one goes out around ${time}.`;
}

/** What a rewrite costs: free for the first few, then a credit each. */
export function rewriteLabel(draft: Pick<OutreachDraft, "freeRewritesLeft">): string {
  if (draft.freeRewritesLeft > 0) return `Rewrite (${draft.freeRewritesLeft} free ${draft.freeRewritesLeft === 1 ? "rewrite" : "rewrites"} left)`;
  return "Rewrite (1 credit)";
}

/** Words as Lumio counts them: "B.Tech", "don't" and "40%" are one word each. */
export function wordCount(text: string): number {
  return text.match(/[\p{L}\p{N}]+(?:['’.\-&][\p{L}\p{N}]+)*/gu)?.length ?? 0;
}

/** The full email as it goes out: the text, then Lumio's footer. */
export function fullText(draft: Pick<OutreachDraft, "content" | "footer">, content = draft.content): string {
  return draft.footer ? `${content}\n\n--\n${draft.footer}` : content;
}

/** A link that opens the candidate's own mail app with the email filled in; Lumio sends nothing for this. */
export function mailtoLink(draft: Pick<OutreachDraft, "recipient" | "subject" | "content" | "footer">): string | null {
  if (!draft.recipient) return null;
  const params = [`subject=${encodeURIComponent(draft.subject ?? "")}`, `body=${encodeURIComponent(fullText(draft))}`];
  return `mailto:${encodeURIComponent(draft.recipient.email).replace("%40", "@")}?${params.join("&")}`;
}

type Source = {
  addEventListener(type: string, listener: (event: MessageEvent<string>) => void): void;
  close(): void;
  onerror: ((event: Event) => void) | null;
};

/**
 * Listens for live draft changes. Returns a function that stops listening. The browser reconnects on its own after a
 * dropped connection; `onReconnect` lets the page reload the list in case it missed something meanwhile.
 */
export function openDraftStream(handlers: {
  onDraft: (draft: OutreachDraft) => void;
  onDelta: (delta: { id: string; text: string; reset: boolean }) => void;
  onQueue?: (queue: SendQueue) => void;
  /** The stream is open for the first time: changes from now on arrive, earlier ones may have been missed. */
  onOpen?: () => void;
  onReconnect?: () => void;
}, create: (url: string) => Source = (url) => new EventSource(url, { withCredentials: true }) as unknown as Source): () => void {
  const source = create(`${apiBaseUrl()}/api/v1/outreach/stream`);
  let dropped = false;
  const parse = <T,>(event: MessageEvent<string>): T | null => {
    try {
      return JSON.parse(event.data) as T;
    } catch {
      return null;
    }
  };
  source.addEventListener("open", () => {
    if (dropped) handlers.onReconnect?.();
    else handlers.onOpen?.();
    dropped = false;
  });
  source.addEventListener("draft", (event) => {
    const draft = parse<OutreachDraft>(event);
    if (draft) handlers.onDraft(draft);
  });
  source.addEventListener("delta", (event) => {
    const delta = parse<{ id: string; text: string; reset: boolean }>(event);
    if (delta) handlers.onDelta(delta);
  });
  source.addEventListener("queue", (event) => {
    const queue = parse<SendQueue>(event);
    if (queue) handlers.onQueue?.(queue);
  });
  source.onerror = () => { dropped = true; };
  return () => source.close();
}
