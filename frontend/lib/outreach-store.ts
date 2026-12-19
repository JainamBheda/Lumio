import { mergeDrafts, upsertDraft, type EmailStyleId, type OutreachDraft } from "./outreach-api.ts";

/**
 * `loaded`: the list has come from the server at least once. `watched`: emails seen being written, kept until the
 * whole group is done. `arrived`: the version of an email that was just written while the candidate looked on.
 */
export type DraftState = {
  drafts: OutreachDraft[]; loaded: boolean; watched: readonly string[]; arrived: Readonly<Record<string, string>>;
};

const INITIAL: DraftState = { drafts: [], loaded: false, watched: [], arrived: {} };

/** Lumio is still writing the email or looking for its address (not waiting to send it). */
export const beingWritten = (draft: Pick<OutreachDraft, "status" | "group">) =>
  draft.group === "IN_PROGRESS" && draft.status !== "SENDING";

/** What is known of an email the moment it is queued, shown until the server's own copy arrives. */
export function queuedDraft(id: string, job: { id: string; title: string; company: string }, style: EmailStyleId): OutreachDraft {
  // The oldest possible date, so any copy from the server replaces this one whatever the browser's clock says.
  const start = new Date(0).toISOString();
  return {
    id, jobId: job.id, jobTitle: job.title, company: job.company, draftType: "EMAIL", style, status: "QUEUED",
    group: "IN_PROGRESS", subject: null, content: "", footer: null, recipient: null, generator: "TEMPLATE", version: 1,
    createdAt: start, updatedAt: start, aiModel: "none", promptVersion: "", notice: null, errorCode: null, freeRewritesLeft: 0,
    readyAt: null, sentAt: null, sentVia: null, bouncedAt: null, attachCv: false, cvFilename: null, followUpTo: null,
    followUpNumber: null, followUpsSent: 0, followUpFrom: null, repliedAt: null,
  };
}

/**
 * The candidate's emails, shared between pages: Apply Jobs adds the ones it queued, so Outreach opens with them already
 * on screen, and coming back to Outreach shows the last list at once while a fresh one loads.
 */
export function createDraftStore() {
  let state = INITIAL;
  const listeners = new Set<() => void>();
  // Finished emails the candidate asked to have rewritten: their next version is shown arriving too.
  const rewriting = new Set<string>();

  function publish(next: DraftState) {
    state = next;
    listeners.forEach((listener) => listener());
  }

  function set(drafts: OutreachDraft[], loaded = state.loaded) {
    const before = new Map(state.drafts.map((draft) => [draft.id, draft]));
    const ids = new Set(drafts.map((draft) => draft.id));
    const writing = drafts.filter(beingWritten).map((draft) => draft.id);
    const arrived = Object.fromEntries(Object.entries(state.arrived).filter(([id]) => ids.has(id)));
    for (const draft of drafts) {
      const earlier = before.get(draft.id);
      if (!earlier || beingWritten(draft) || !draft.content || earlier.updatedAt === draft.updatedAt) continue;
      if (beingWritten(earlier) || rewriting.has(draft.id)) arrived[draft.id] = draft.updatedAt;
    }
    // Emails queued after the last group finished are a new group.
    const group = writing.length > 0 && !state.drafts.some(beingWritten) ? [] : state.watched;
    publish({ drafts, loaded, watched: [...new Set([...group, ...writing])].filter((id) => ids.has(id)), arrived });
  }

  return {
    subscribe(listener: () => void) {
      listeners.add(listener);
      return () => void listeners.delete(listener);
    },
    getSnapshot: () => state,
    getServerSnapshot: () => INITIAL,
    /** A list from the server: it decides which emails there are, the newer copy of each one wins. */
    load: (saved: OutreachDraft[]) => set(mergeDrafts(state.drafts, saved), true),
    /** One email that changed. */
    put: (draft: OutreachDraft) => set(upsertDraft(state.drafts, draft)),
    /** Emails just queued from another page. */
    queued(drafts: OutreachDraft[]) {
      const ids = new Set(drafts.map((draft) => draft.id));
      set([...drafts, ...state.drafts.filter((draft) => !ids.has(draft.id))]);
    },
    /** A rewrite was asked for; call the returned function when it has finished or failed. */
    rewriting(id: string) {
      rewriting.add(id);
      return () => void rewriting.delete(id);
    },
    /** The arrival of an email has been shown; it isn't shown again. */
    shown(id: string) {
      if (!(id in state.arrived)) return;
      publish({ ...state, arrived: Object.fromEntries(Object.entries(state.arrived).filter(([key]) => key !== id)) });
    },
    /** Stops following a group that has finished. */
    unwatch() {
      if (state.watched.length > 0 && !state.drafts.some(beingWritten)) publish({ ...state, watched: [] });
    },
    /** Forgets everything when a different account may sign in, so it is never shown to them. */
    reset() {
      rewriting.clear();
      publish(INITIAL);
    },
  };
}

export const draftStore = createDraftStore();
