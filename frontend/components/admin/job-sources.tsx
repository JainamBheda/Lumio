"use client";

import { useEffect, useState } from "react";

import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { Textarea } from "@/components/ui/textarea";
import {
  disableSource, enableSource, reviewSource, sourceAudit, syncSource, verifySource, type SourceAudit, type SourceHealth,
} from "@/lib/career-api";
import { sourceLabel } from "@/lib/job-search";
import {
  filterSources, groupCounts, isSyncing, needsAttention, REVIEW_NOTE_MIN, SOURCE_GROUPS, sourceGroup, sourceState, syncBlocker,
  type SourceGroup,
} from "@/lib/job-sources";
import { cn } from "@/lib/utils";

const PAGE = 20;
const when = (value: string | null) => (value ? new Date(value).toLocaleString() : "never");
const day = (value: string | null) => (value ? new Date(value).toLocaleDateString() : "never");

type Act = (key: string, action: () => Promise<string>) => Promise<void>;

/**
 * Steps 2 and 3 of getting jobs: approve the employers added, then watch their jobs arrive. Every employer is in one
 * list, filtered by what there is to do. `reload` reads the list again.
 */
export function JobSources({ sources, reload, group, onGroup }: {
  sources: SourceHealth[] | null; reload: () => Promise<void>; group: SourceGroup | "ALL"; onGroup: (group: SourceGroup | "ALL") => void;
}) {
  const [query, setQuery] = useState("");
  const [provider, setProvider] = useState("");
  const [limit, setLimit] = useState(PAGE);
  const [pending, setPending] = useState("");
  const [message, setMessage] = useState("");

  // Syncs run in the background: while one is under way, refresh every few seconds to show its outcome.
  const syncing = sources?.some(isSyncing) ?? false;
  useEffect(() => {
    if (!syncing) return;
    const timer = setInterval(() => void reload(), 4000);
    return () => clearInterval(timer);
  }, [syncing, reload]);

  /** Runs one operator action, then reloads so the figures are current. */
  const run: Act = async (key, action) => {
    setPending(key);
    setMessage("");
    try {
      setMessage(await action());
    } catch (error) {
      setMessage(error instanceof Error ? error.message : "The action could not be completed.");
    }
    await reload();
    setPending("");
  };

  const all = sources ?? [];
  const counts = groupCounts(all);
  const shown = filterSources(all, { group, provider, query });
  const providers = [...new Set(all.map((source) => source.provider))].sort((a, b) => sourceLabel(a).localeCompare(sourceLabel(b)));
  const choices: [SourceGroup | "ALL", string, number][] = [
    ...SOURCE_GROUPS.map(([id, label]): [SourceGroup, string, number] => [id, label, counts[id]]), ["ALL", "All", all.length],
  ];

  return (
    <Card>
      <CardHeader>
        <CardTitle>2. Approve, and jobs arrive</CardTitle>
        <CardDescription>Read the job board&apos;s terms, then approve the employer. Its jobs are fetched on a schedule from then on.</CardDescription>
      </CardHeader>
      <CardContent className="space-y-4 text-sm">
        <div role="group" aria-label="Show employers" className="flex flex-wrap gap-2">
          {choices.map(([id, label, count]) => (
            <button key={id} type="button" aria-pressed={group === id} onClick={() => { onGroup(id); setLimit(PAGE); }}
              className={cn("rounded-full border px-3 py-1 transition-colors",
                group === id ? "border-foreground bg-foreground text-background" : "text-muted-foreground hover:bg-muted hover:text-foreground")}>
              {label} <span className="ml-1 text-xs tabular-nums">{sources ? count : "…"}</span>
            </button>
          ))}
        </div>
        <div className="grid gap-2 sm:grid-cols-[2fr_1fr]">
          <Input type="search" aria-label="Find an employer" placeholder="Find an employer" value={query} onChange={(e) => { setQuery(e.target.value); setLimit(PAGE); }} />
          <select aria-label="Platform" className="h-9 rounded-lg border border-input bg-card px-3" value={provider} onChange={(e) => { setProvider(e.target.value); setLimit(PAGE); }}>
            <option value="">Every platform</option>
            {providers.map((value) => <option key={value} value={value}>{sourceLabel(value)}</option>)}
          </select>
        </div>
        {message ? <p role="status" className="rounded-lg bg-muted/40 p-3">{message}</p> : null}

        {group === "APPROVAL" && shown.length > 1 ? (
          <ApproveTogether key={provider} sources={shown} provider={provider} busy={pending !== ""} run={run} />
        ) : null}

        {!sources ? <p className="text-muted-foreground">Loading employers…</p> : null}
        {sources && shown.length === 0 ? (
          <p className="text-muted-foreground">{all.length === 0 ? "No employers yet. Add one above." : "Nothing here."}</p>
        ) : null}
        <ul className="divide-y rounded-lg border empty:hidden">
          {shown.slice(0, limit).map((source) => <SourceRow key={source.id} source={source} pending={pending} run={run} />)}
        </ul>
        {shown.length > limit ? (
          <Button variant="outline" size="sm" onClick={() => setLimit(limit + PAGE)}>Show more ({shown.length - limit} left)</Button>
        ) : null}
      </CardContent>
    </Card>
  );
}

/** One decision for every waiting employer on a platform, since they share its terms. Each is recorded on its own. */
function ApproveTogether({ sources, provider, busy, run }: { sources: SourceHealth[]; provider: string; busy: boolean; run: Act }) {
  const [note, setNote] = useState("");
  const [done, setDone] = useState(0);
  if (!provider) return <p className="text-muted-foreground">Choose a platform to approve its employers together.</p>;
  const label = sourceLabel(provider);
  const approve = () => run("together", async () => {
    let approved = 0;
    setDone(0);
    try {
      for (const source of sources) {
        await reviewSource(source.id, "APPROVED", note);
        approved += 1;
        setDone(approved);
      }
    } catch (error) {
      throw new Error(`${approved} of ${sources.length} approved, then it stopped: ${error instanceof Error ? error.message : "the server didn't answer."}`);
    }
    return `${approved} ${label} employers approved. Their jobs arrive over the next syncs.`;
  });
  return (
    <details className="rounded-lg border p-3">
      <summary className="cursor-pointer font-medium">Approve these {sources.length} {label} employers together</summary>
      <div className="mt-3 space-y-2">
        <Textarea rows={2} maxLength={2000} aria-label={`Review note for ${label}`} placeholder={`Which ${label} terms did you read, on what date, and what do they allow?`} value={note} onChange={(e) => setNote(e.target.value)} />
        <Button size="sm" disabled={busy || note.trim().length < REVIEW_NOTE_MIN} onClick={() => void approve()}>
          {busy && done > 0 ? `Approving ${done} of ${sources.length}…` : `Approve all ${sources.length}`}
        </Button>
        <p className="text-xs text-muted-foreground">Your note, at least {REVIEW_NOTE_MIN} characters, is kept with every one of them.</p>
      </div>
    </details>
  );
}

function SourceRow({ source, pending, run }: { source: SourceHealth; pending: string; run: Act }) {
  const [reviewing, setReviewing] = useState(false);
  const [note, setNote] = useState(source.policyNote ?? "");
  const [audit, setAudit] = useState<SourceAudit[] | null>(null);
  const state = sourceState(source);
  const group = sourceGroup(source);
  const last = source.lastRun;
  const blocker = syncBlocker(source);
  const syncing = isSyncing(source);
  const busy = pending !== "";
  const problem = needsAttention(state);

  const act = (action: () => Promise<string>) => void run(source.id, action);
  const decide = (decision: "APPROVED" | "REJECTED") => act(async () => {
    await reviewSource(source.id, decision, note);
    return decision === "APPROVED" ? `${source.company} approved.` : `${source.company} rejected.`;
  });
  const toggle = () => act(async () => {
    await (source.enabled ? disableSource(source.id) : enableSource(source.id));
    return `${source.company} turned ${source.enabled ? "off" : "on"}.`;
  });
  const sync = () => act(async () => {
    const result = await syncSource(source.id);
    return result.status === "RUNNING" ? `${source.company}: getting jobs. This list updates when it finishes.` : `${source.company}: sync ${result.status.toLowerCase()}.`;
  });

  return (
    <li className="space-y-2 p-3">
      <div className="flex flex-wrap items-center gap-x-3 gap-y-2">
        <div className="min-w-0 flex-1 basis-56">
          <p className="font-medium">{source.company} <span className="font-normal text-muted-foreground">· {sourceLabel(source.provider)}</span></p>
          <p className="text-muted-foreground">
            {group === "APPROVAL"
              ? source.lastVerifiedCount === null ? "Not checked yet" : `${source.lastVerifiedCount} jobs on the board when checked`
              : `${source.activeJobs} jobs · ${source.jobsAddedLast7Days} new this week · last fetched ${day(source.lastSuccessfulRunAt)}`}
          </p>
          {problem ? <p className="break-words text-destructive">{source.lastError ?? "The last fetch didn't finish."}</p> : null}
        </div>
        <Badge variant={problem ? "destructive" : group === "WORKING" ? "secondary" : "outline"}>{syncing ? "Getting jobs…" : state}</Badge>
        {group === "APPROVAL" ? (
          <Button size="sm" disabled={busy} aria-expanded={reviewing} onClick={() => setReviewing(!reviewing)}>Review</Button>
        ) : source.enabled && blocker === null ? (
          <Button size="sm" variant="outline" disabled={busy} onClick={sync}>{pending === source.id ? "Working…" : problem ? "Try again" : "Get jobs now"}</Button>
        ) : !source.enabled ? <Button size="sm" variant="outline" disabled={busy} onClick={toggle}>Turn on</Button> : null}
      </div>

      {reviewing && group === "APPROVAL" ? (
        <Review source={source} note={note} onNote={setNote} busy={busy} decide={decide} />
      ) : null}

      <details className="text-muted-foreground">
        <summary className="cursor-pointer text-xs">Details</summary>
        <div className="mt-2 space-y-2">
          <p className="break-all">Board: {source.boardId}{source.careersUrl ? <> · <a className="link-brand" href={source.careersUrl} target="_blank" rel="noreferrer">Careers page</a></> : null}</p>
          <p>
            Last successful sync {when(source.lastSuccessfulRunAt)}{source.nextSyncAt ? ` · next ${when(source.nextSyncAt)}` : ""}
            {source.consecutiveFailures > 0 ? ` · ${source.consecutiveFailures} failed in a row` : ""}
          </p>
          {last ? (
            <p>
              Last run {last.status.toLowerCase()}: {last.discovered} fetched, {last.created} new, {last.updated} updated, {last.closed} closed,{" "}
              {last.skipped} skipped, {last.failed} failed, {last.rateLimitResponses} rate-limit responses
              {last.durationMs === null ? "" : `, ${(last.durationMs / 1000).toFixed(1)}s`}
            </p>
          ) : null}
          <p>
            Board check {source.verificationStatus.toLowerCase()}{source.lastVerifiedAt ? ` on ${when(source.lastVerifiedAt)}` : ""}
            {source.lastVerifiedCount === null ? "" : ` (${source.lastVerifiedCount} jobs)`}
          </p>
          <div className="flex flex-wrap gap-2">
            <Button size="sm" variant="outline" disabled={busy} onClick={() => act(async () => {
              const checked = await verifySource(source.id);
              return checked.verificationStatus === "VERIFIED" ? `${source.company}: the board answered.` : `${source.company}: check failed (${checked.lastError}).`;
            })}>Check the board</Button>
            <Button size="sm" variant="outline" disabled={busy} onClick={toggle}>{source.enabled ? "Turn off" : "Turn on"}</Button>
            <Button size="sm" variant="ghost" onClick={() => void (audit ? Promise.resolve(setAudit(null)) : sourceAudit(source.id).then(setAudit).catch(() => setAudit([])))}>
              {audit ? "Hide history" : "Show history"}
            </Button>
          </div>
          {audit ? (
            <ul className="space-y-1 text-xs">
              {audit.length === 0 ? <li>No history.</li> : null}
              {audit.map((entry) => (
                <li key={`${entry.createdAt}-${entry.action}`}>{when(entry.createdAt)} · {entry.actor} · {entry.action.replaceAll("_", " ").toLowerCase()}{entry.detail ? ` · ${entry.detail}` : ""}</li>
              ))}
            </ul>
          ) : null}
          {group === "APPROVAL" ? null : (
            <details>
              <summary className="cursor-pointer text-xs">Change the approval ({source.policyStatus.toLowerCase()})</summary>
              <div className="mt-2"><Review source={source} note={note} onNote={setNote} busy={busy} decide={decide} /></div>
            </details>
          )}
        </div>
      </details>
    </li>
  );
}

function Review({ source, note, onNote, busy, decide }: {
  source: SourceHealth; note: string; onNote: (note: string) => void; busy: boolean; decide: (decision: "APPROVED" | "REJECTED") => void;
}) {
  return (
    <div className="space-y-2">
      <Textarea rows={2} maxLength={2000} aria-label={`Review note for ${source.company}`} placeholder="Which terms did you read, on what date, and what do they allow?" value={note} onChange={(e) => onNote(e.target.value)} />
      <div className="flex flex-wrap items-center gap-2">
        <Button size="sm" disabled={busy || note.trim().length < REVIEW_NOTE_MIN} onClick={() => decide("APPROVED")}>Approve</Button>
        <Button size="sm" variant="outline" disabled={busy} onClick={() => decide("REJECTED")}>Reject</Button>
        {note.trim().length < REVIEW_NOTE_MIN ? <span className="text-xs text-muted-foreground">Write at least {REVIEW_NOTE_MIN} characters to approve.</span> : null}
      </div>
    </div>
  );
}
