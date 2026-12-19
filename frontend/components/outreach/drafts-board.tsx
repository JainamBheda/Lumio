"use client";

import Link from "next/link";
import { usePathname, useRouter, useSearchParams } from "next/navigation";
import { useCallback, useEffect, useRef, useState, useSyncExternalStore } from "react";
import { toast } from "sonner";

import { ErrorState } from "@/components/common/error-state";
import { PageHeader } from "@/components/common/page-header";
import { EmailDraftCard, type Run, type Sender } from "@/components/outreach/email-draft-card";
import { OtherDrafts } from "@/components/outreach/other-drafts";
import { SendAllSheet } from "@/components/outreach/send-all-sheet";
import { GroupStatus } from "@/components/outreach/writing";
import { Button } from "@/components/ui/button";
import { Skeleton } from "@/components/ui/skeleton";
import { outreachOptions, searchJobs, type OutreachOptions } from "@/lib/career-api";
import { creditStore } from "@/lib/credits-api";
import { getTopMatches } from "@/lib/matches-api";
import {
  applyDelta, filterCounts, filterFromParam, FILTERS, followUpDue, followUpsFirst, getSendQueue, getStyles, inFilter, listDrafts,
  openDraftStream, queueText, resumeSending, sendable, sendDrafts, sendSummary, statusLabel,
  type DraftFilter, type OutreachDraft, type SendQueue, type StyleInfo,
} from "@/lib/outreach-api";
import { beingWritten, draftStore } from "@/lib/outreach-store";
import { cn } from "@/lib/utils";
import { groupProgress } from "@/lib/writing-progress";

const EMPTY: Record<DraftFilter, { title: string; description: string }> = {
  ALL: {
    title: "No emails yet",
    description: "Choose Auto Apply on a job in Apply Jobs. Pentalamp writes the email from your confirmed CV to the hiring address the employer published, and you send it from here.",
  },
  READY: { title: "Nothing ready yet", description: "Emails appear here once they have an address and their text is checked." },
  NEEDS_YOU: { title: "Nothing needs you", description: "When Pentalamp can't find a published address, the email waits here for you to add one." },
  IN_PROGRESS: { title: "Nothing in progress", description: "Emails being written or waiting to send show their progress here." },
  SENT: { title: "Nothing sent yet", description: "Emails you send from Gmail, or mark as sent from your own mail app, move here. The job is tracked in Applications, and you can follow up after a few days." },
  CLOSED: { title: "Nothing closed", description: "Emails you close move here." },
};

function CardSkeleton() {
  return (
    <div className="rounded-xl border bg-card p-4 sm:p-5" aria-hidden="true">
      <div className="flex gap-3">
        <Skeleton className="size-11 rounded-lg" />
        <div className="flex-1 space-y-2">
          <Skeleton className="h-4 w-1/2" />
          <Skeleton className="h-3 w-1/3" />
        </div>
      </div>
      <div className="mt-4 space-y-2">
        <Skeleton className="h-16 w-full" />
        <Skeleton className="h-32 w-full" />
      </div>
    </div>
  );
}

type JobChoice = { id: string; title: string; company: string };
/** How many jobs "Write something else" offers. */
const JOB_CHOICES = 50;

/**
 * Jobs to write something else for: the best matches, which are already scored, then whatever a search adds when there
 * are few of them. That search scores listings as it runs, so the matches are shown without waiting for it.
 */
async function loadJobChoices(show: (jobs: JobChoice[]) => void) {
  const best: JobChoice[] = await getTopMatches().then((page) => page.items).catch(() => []);
  if (best.length > 0) show(best);
  if (best.length >= JOB_CHOICES) return;
  const found = await searchJobs({ sort: "BEST_MATCH", size: JOB_CHOICES }).then((page) => page.items).catch(() => []);
  const known = new Set(best.map((job) => job.id));
  show([...best, ...found.filter((job) => !known.has(job.id))].slice(0, JOB_CHOICES));
}

/** The candidate's emails, grouped by what they need, updated live while Lumio works on them. */
export function DraftsBoard() {
  const router = useRouter();
  const pathname = usePathname();
  const params = useSearchParams();
  const filter = filterFromParam(params.get("filter"));
  // The email just drafted on Apply Jobs (`?draft=`): scrolled to once and outlined.
  const focus = params.get("draft");
  const focused = useRef<string | null>(null);

  // Shared with Apply Jobs, so emails queued there are on screen before the list has loaded.
  const { drafts, loaded, watched, arrived } = useSyncExternalStore(draftStore.subscribe, draftStore.getSnapshot, draftStore.getServerSnapshot);
  const [live, setLive] = useState<Record<string, string>>({});
  const [styles, setStyles] = useState<StyleInfo[]>([]);
  const [options, setOptions] = useState<OutreachOptions | null>(null);
  const [jobs, setJobs] = useState<JobChoice[] | null>(null);
  const [error, setError] = useState("");
  const loading = !loaded && !error;
  const [busy, setBusy] = useState<Set<string>>(new Set());
  const [queue, setQueue] = useState<SendQueue | null>(null);
  const [sendingAll, setSendingAll] = useState(false);
  const [resuming, setResuming] = useState(false);
  const known = useRef<Map<string, OutreachDraft>>(new Map());

  useEffect(() => {
    known.current = new Map(drafts.map((draft) => [draft.id, draft]));
  }, [drafts]);

  // The emails are asked for first, since a browser opens only a few connections at once, and show as soon as they
  // arrive. Styles, AI options and the send queue fill in on their own.
  const load = useCallback(async () => {
    const saved = listDrafts();
    void getStyles().then((catalog) => setStyles(catalog.styles)).catch(() => undefined);
    void getSendQueue().then(setQueue).catch(() => setQueue(null));
    void outreachOptions().then(setOptions).catch(() => setOptions(null));
    try {
      draftStore.load(await saved);
      setError("");
    } catch (problem) {
      setError(problem instanceof Error ? problem.message : "Couldn't load your emails.");
    }
  }, []);

  useEffect(() => {
    const timer = setTimeout(() => void load(), 0);
    return () => clearTimeout(timer);
  }, [load]);

  // Only "Write something else" needs jobs, so they load after the emails.
  useEffect(() => {
    if (!loaded) return;
    let active = true;
    void loadJobChoices((items) => { if (active) setJobs(items); });
    return () => { active = false; };
  }, [loaded]);

  // A finished group has been seen once the candidate leaves the page.
  useEffect(() => () => draftStore.unwatch(), []);

  useEffect(() => {
    if (!focus || focused.current === focus) return;
    const node = document.getElementById(`email-${focus}`);
    if (!node) return;
    focused.current = focus;
    node.scrollIntoView({ block: "center", behavior: "smooth" });
    node.focus({ preventScroll: true });
  }, [focus, drafts]);

  // Progress and finished emails arrive as they happen; the credit balance is reloaded when one settles.
  useEffect(() => openDraftStream({
    onDraft: (draft) => {
      const before = known.current.get(draft.id);
      if (before?.group === "IN_PROGRESS" && draft.group !== "IN_PROGRESS") void creditStore.refresh();
      draftStore.put(draft);
      if (draft.status !== "DRAFTING") setLive((current) => applyDelta(current, { id: draft.id, text: "", reset: true }));
    },
    onDelta: (delta) => setLive((current) => applyDelta(current, delta)),
    onQueue: setQueue,
    // An email can finish after the list was read and before the stream opened; reading it again catches that.
    onOpen: () => void listDrafts().then(draftStore.load).catch(() => undefined),
    onReconnect: () => void load(),
  }), [load]);

  // Only the emails the candidate picked are added to the queue; the server sends them one at a time.
  const send = useCallback(async (ids: string[]): Promise<boolean> => {
    setBusy((current) => new Set([...current, ...ids]));
    try {
      const result = await sendDrafts(ids);
      setQueue(result.queue);
      if (result.skipped.length > 0) toast.warning(sendSummary(result));
      else toast.success(sendSummary(result));
      const saved = await listDrafts().catch(() => null);
      if (saved) draftStore.load(saved);
      return result.queued.length > 0;
    } catch (problem) {
      toast.error(problem instanceof Error ? problem.message : "Those emails couldn't be sent.");
      void getSendQueue().then(setQueue).catch(() => undefined);
      return false;
    } finally {
      setBusy((current) => { const next = new Set(current); for (const id of ids) next.delete(id); return next; });
    }
  }, []);

  async function resume() {
    setResuming(true);
    try {
      setQueue(await resumeSending());
      toast.success("Sending again.");
    } catch (problem) {
      toast.error(problem instanceof Error ? problem.message : "Sending couldn't be restarted.");
    } finally {
      setResuming(false);
    }
  }

  const runFor = useCallback((id: string): Run => async (action, done) => {
    setBusy((current) => new Set(current).add(id));
    try {
      const result = await action();
      if (result) draftStore.put(result);
      else await load();
      if (result?.notice) toast.warning(result.notice);
      else if (done) toast.success(done);
      void creditStore.refresh();
      return true;
    } catch (problem) {
      toast.error(problem instanceof Error ? problem.message : "That couldn't be completed.");
      return false;
    } finally {
      setBusy((current) => { const next = new Set(current); next.delete(id); return next; });
    }
  }, [load]);

  const styled = drafts.filter((draft) => draft.style !== null);
  const other = drafts.filter((draft) => draft.style === null);
  const counts = filterCounts(styled);
  const inView = styled.filter((draft) => inFilter(draft, filter));
  const shown = filter === "SENT" ? followUpsFirst(inView) : inView;
  const due = styled.filter((draft) => followUpDue(draft)).length;
  const ready = sendable(styled);
  const connected = queue?.gmail === "CONNECTED";
  const sender: Sender | null = queue ? { gmail: queue.gmail, from: queue.fromAddress, cv: queue.cv, send } : null;
  const status = queue ? queueText(queue) : null;
  const needsInbox = queue?.pauseCode === "GMAIL_NOT_CONNECTED" || queue?.pauseCode === "GMAIL_RECONNECT";

  const group = groupProgress(drafts, watched);
  const firstWritten = shown.find(beingWritten)?.id;
  const latest = drafts.find((draft) => arrived[draft.id] === draft.updatedAt);

  function choose(next: DraftFilter) {
    router.replace(next === "ALL" ? pathname : `${pathname}?filter=${next}`, { scroll: false });
  }

  function openDraft(id: string) {
    router.replace(`${pathname}?draft=${encodeURIComponent(id)}`, { scroll: false });
  }

  return (
    <div className="space-y-6">
      <PageHeader eyebrow="Outreach" title="Your emails"
        description="Pentalamp writes each email from your confirmed CV, addressed to a hiring contact the employer published. An email goes out from your Gmail only when you click Send; you can also open it in your mail app or copy it."
        actions={(
          <div className="flex flex-wrap gap-2">
            {connected && ready.length > 0 ? (
              <Button onClick={() => setSendingAll(true)} disabled={loading}>Send all ready ({ready.length})</Button>
            ) : null}
            <Button asChild variant="outline"><Link href="/jobs">Choose jobs to draft</Link></Button>
          </div>
        )} />

      {error ? <ErrorState title="Your emails could not be loaded" description={error}
        retry={<Button variant="outline" onClick={() => { setError(""); void load(); }}>Try again</Button>} /> : null}

      <p role="status" className="sr-only">{latest && !group ? `${latest.jobTitle} at ${latest.company}: ${statusLabel(latest).text}` : ""}</p>
      {group ? (
        <GroupStatus progress={group} onDismiss={draftStore.unwatch}
          onRead={() => { choose(group.done > group.needYou ? "READY" : "NEEDS_YOU"); draftStore.unwatch(); }} />
      ) : null}

      {status && queue ? (
        <div role="status" className={cn("flex flex-wrap items-center gap-3 rounded-xl border p-3 text-sm",
          queue.paused ? "border-amber bg-amber/20" : "bg-muted/40")}>
          <p className="min-w-0 flex-1">{status}</p>
          {queue.paused && needsInbox ? (
            <Button size="sm" variant="outline" asChild><Link href="/settings#inbox">Open Settings</Link></Button>
          ) : null}
          {queue.paused && connected ? (
            <Button size="sm" onClick={() => void resume()} disabled={resuming}>{resuming ? "Resuming…" : "Resume sending"}</Button>
          ) : null}
        </div>
      ) : null}

      {!loading && queue && ready.length > 0 && (queue.gmail === "NOT_CONNECTED" || queue.gmail === "RECONNECT") ? (
        <p className="text-sm text-muted-foreground">
          <Link className="font-medium text-foreground underline underline-offset-2" href="/settings#inbox">
            {queue.gmail === "RECONNECT" ? "Reconnect Gmail" : "Connect Gmail"}
          </Link> to send your {ready.length} ready {ready.length === 1 ? "email" : "emails"} from your own inbox.
        </p>
      ) : null}

      {!loading && due > 0 && filter !== "SENT" ? (
        <div className="flex flex-wrap items-center gap-3 rounded-xl border border-amber bg-amber/15 p-3 text-sm">
          <p className="min-w-0 flex-1">
            {due === 1 ? "1 sent email has waited a few days" : `${due} sent emails have waited a few days`}. If nobody answered, you can write a short follow-up.
          </p>
          <Button size="sm" variant="outline" onClick={() => choose("SENT")}>Show sent emails</Button>
        </div>
      ) : null}

      {queue && connected ? (
        <SendAllSheet open={sendingAll} onOpenChange={setSendingAll} drafts={ready} queue={queue} onConfirm={send} />
      ) : null}

      <div role="group" aria-label="Show emails" className="flex flex-wrap gap-2">
        {FILTERS.map((entry) => (
          <button key={entry.filter} type="button" aria-pressed={filter === entry.filter} onClick={() => choose(entry.filter)}
            className={cn("rounded-full border px-3 py-1 text-sm transition-colors",
              filter === entry.filter ? "border-foreground bg-foreground text-background" : "text-muted-foreground hover:bg-muted hover:text-foreground")}>
            {entry.label} <span className="ml-1 tabular-nums text-xs">{loading ? "…" : counts[entry.filter]}</span>
          </button>
        ))}
      </div>

      {loading && drafts.length === 0 ? (
        <div className="space-y-3" aria-busy="true" aria-label="Loading emails"><CardSkeleton /><CardSkeleton /></div>
      ) : shown.length === 0 && !error ? (
        <div className="rounded-xl border border-dashed p-8 text-center">
          <h2 className="font-semibold">{EMPTY[filter].title}</h2>
          <p className="mx-auto mt-1 max-w-md text-sm text-muted-foreground">{EMPTY[filter].description}</p>
          {filter === "ALL" ? <div className="mt-4"><Button asChild><Link href="/jobs">Go to Apply Jobs</Link></Button></div> : null}
        </div>
      ) : (
        <div className="space-y-3">
          {shown.map((draft) => (
            <div key={draft.id} id={`email-${draft.id}`} tabIndex={-1} className={cn("scroll-mt-24 rounded-xl outline-none",
              focus === draft.id && "ring-2 ring-brand ring-offset-2 ring-offset-background")}>
              <EmailDraftCard draft={draft} live={live[draft.id]} styles={styles} options={options}
                pending={busy.has(draft.id)} run={runFor(draft.id)} sender={sender} onOpen={openDraft}
                tips={draft.id === (shown.some((other) => other.id === focus && beingWritten(other)) ? focus : firstWritten)}
                arrived={arrived[draft.id] === draft.updatedAt} onShown={() => draftStore.shown(draft.id)} />
            </div>
          ))}
        </div>
      )}

      {loading ? null : <OtherDrafts drafts={other} jobs={jobs} options={options} pending={busy.has("other")} run={runFor("other")} />}
    </div>
  );
}
