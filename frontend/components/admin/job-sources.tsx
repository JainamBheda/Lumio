"use client";

import { useCallback, useEffect, useState, type FormEvent } from "react";

import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { Textarea } from "@/components/ui/textarea";
import {
  adminSources,
  createSource,
  disableSource,
  discoverBoards,
  enableSource,
  importSourceRegistry,
  reviewSource,
  sourceAudit,
  syncSource,
  verifySource,
  type BoardDiscovery,
  type SourceAudit,
  type SourceHealth,
} from "@/lib/career-api";
import { sourceLabel } from "@/lib/job-search";
import { isSyncing, needsAttention, sourceState, syncBlocker } from "@/lib/job-sources";

const when = (value: string | null) => (value ? new Date(value).toLocaleString() : "never");
const emptySource = { company: "", provider: "LEVER", boardId: "", careersUrl: "", website: "", industry: "" };

/** Platforms an operator can add, with what their board identifier looks like. */
const PLATFORMS: [string, string, string][] = [
  ["LEVER", "Lever", "Board, as in jobs.lever.co/acme"],
  ["GREENHOUSE", "Greenhouse", "Board, as in job-boards.greenhouse.io/acme"],
  ["ASHBY", "Ashby", "Board, as in jobs.ashbyhq.com/acme"],
  ["SMARTRECRUITERS", "SmartRecruiters", "Company, as in jobs.smartrecruiters.com/Acme"],
  ["WORKABLE", "Workable", "Account, as in apply.workable.com/acme"],
  ["RECRUITEE", "Recruitee", "Subdomain, as in acme.recruitee.com"],
  ["PERSONIO", "Personio", "Subdomain, as in acme.jobs.personio.de, or the full .com host"],
  ["WORKDAY", "Workday (unofficial)", "Host and site, as in acme.wd3.myworkdayjobs.com/External"],
  ["KEKA", "Keka", "Subdomain, as in acme.keka.com/careers"],
  ["ZOHO_RECRUIT", "Zoho Recruit", "Host, as in acme.zohorecruit.in"],
  ["ORACLE", "Oracle Recruiting", "Host and site, as in acme.fa.us2.oraclecloud.com/CX_1"],
  ["JOBICY", "Jobicy feed", "A region such as india, or all"],
  ["REMOTE_OK", "Remote OK feed", "all"],
  ["ADZUNA", "Adzuna search (needs keys)", "all, keywords, or keywords@city"],
  ["JOOBLE", "Jooble search (needs a key)", "all, keywords, or keywords@city"],
  ["CAREERS_PAGE", "Company careers page", "The page address"],
];

const boardHint = (provider: string) => PLATFORMS.find(([value]) => value === provider)?.[2] ?? "Board identifier";

export function JobSources({ onChanged }: { onChanged: () => void }) {
  const [sources, setSources] = useState<SourceHealth[]>([]);
  const [loading, setLoading] = useState(true);
  const [pending, setPending] = useState("");
  const [message, setMessage] = useState("");
  const [form, setForm] = useState(emptySource);
  const [lookup, setLookup] = useState({ company: "", careersUrl: "" });
  const [found, setFound] = useState<BoardDiscovery | null>(null);

  const load = useCallback(async () => {
    try {
      setSources(await adminSources());
    } catch (error) {
      setMessage(error instanceof Error ? error.message : "Sources are unavailable.");
    } finally {
      setLoading(false);
    }
  }, []);
  useEffect(() => {
    const timer = setTimeout(() => void load(), 0);
    return () => clearTimeout(timer);
  }, [load]);
  // Syncs run in the background: while one is under way, refresh every few seconds to show its outcome.
  const syncing = sources.some(isSyncing);
  useEffect(() => {
    if (!syncing) return;
    const timer = setInterval(() => {
      void load();
      onChanged();
    }, 4000);
    return () => clearInterval(timer);
  }, [syncing, load, onChanged]);

  /** Runs one operator action, then reloads so the health figures are current. */
  async function run(key: string, action: () => Promise<string>) {
    setPending(key);
    setMessage("");
    try {
      setMessage(await action());
    } catch (error) {
      setMessage(error instanceof Error ? error.message : "The action could not be completed.");
    }
    await load();
    onChanged();
    setPending("");
  }

  async function add(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    await run("add", async () => {
      const created = await createSource(form);
      setForm(emptySource);
      return created.policyStatus === "APPROVED"
        ? "Source added and approved by the provider setting. It syncs on the next scheduler pass."
        : "Source added. It stays inactive until you approve its policy review.";
    });
  }

  async function discover(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setFound(null);
    await run("discover", async () => {
      const result = await discoverBoards(lookup.careersUrl);
      setFound(result);
      const usable = result.candidates.filter((candidate) => candidate.postings !== null).length;
      return usable ? `${usable} readable source${usable === 1 ? "" : "s"} found.` : "No readable source found.";
    });
  }

  return (
    <Card>
      <CardHeader>
        <CardTitle>Job sources</CardTitle>
        <CardDescription>
          A source is ingested only after its policy review is approved, here or for its whole provider through
          LUMIO_JOB_APPROVED_PROVIDERS. Approved sources sync automatically on their schedule; Sync now is only for
          an immediate refresh. Candidates always apply on the employer&apos;s own page.
        </CardDescription>
      </CardHeader>
      <CardContent className="space-y-4">
        <div className="flex flex-wrap items-center gap-3">
          <Button
            variant="outline"
            disabled={pending === "import"}
            onClick={() => void run("import", async () => {
              const result = await importSourceRegistry();
              return `${result.added} sources added, ${result.skipped} skipped.`;
            })}
          >
            Import verified registry
          </Button>
          {message ? <p role="status" className="text-sm text-muted-foreground">{message}</p> : null}
        </div>

        <details className="text-sm">
          <summary className="cursor-pointer font-medium">Find job boards from a careers page</summary>
          <form onSubmit={discover} className="mt-3 grid gap-3 sm:grid-cols-2">
            <Input required maxLength={200} aria-label="Company name for discovery" placeholder="Company name" value={lookup.company} onChange={(e) => setLookup({ ...lookup, company: e.target.value })} />
            <Input required type="url" aria-label="Careers page to inspect" placeholder="https://company.com/careers" value={lookup.careersUrl} onChange={(e) => setLookup({ ...lookup, careersUrl: e.target.value })} />
            <div className="sm:col-span-2">
              <Button type="submit" disabled={pending === "discover"}>{pending === "discover" ? "Reading the page…" : "Find boards"}</Button>
              <span className="ml-3 text-muted-foreground">Reads the page only where its robots.txt allows. Reading job pages one by one can take a minute.</span>
            </div>
          </form>
          {found ? (
            <div className="mt-3 space-y-2">
              {found.candidates.map((candidate) => (
                <div key={`${candidate.provider}-${candidate.boardId}`} className="flex flex-wrap items-center gap-3 rounded-lg border p-3">
                  <p className="min-w-0 flex-1 break-all">
                    <span className="font-medium">{sourceLabel(candidate.provider)}</span> · {candidate.boardId} ·{" "}
                    {candidate.postings !== null
                      ? `${candidate.postings} open postings${candidate.indiaPostings === null ? "" : `, ${candidate.indiaPostings} in India or open to India`}`
                      : candidate.error}
                  </p>
                  {candidate.postings !== null ? (
                    <Button size="sm" variant="outline" disabled={pending === "add" || !lookup.company.trim()} onClick={() => void run("add", async () => {
                      await createSource({ company: lookup.company.trim(), provider: candidate.provider, boardId: candidate.boardId, careersUrl: found.pageUrl });
                      return "Source added. It stays inactive until you approve its policy review.";
                    })}>Add as source</Button>
                  ) : null}
                </div>
              ))}
              {found.note ? <p className="text-muted-foreground">{found.note}</p> : null}
            </div>
          ) : null}
        </details>

        <details className="text-sm">
          <summary className="cursor-pointer font-medium">Add a source</summary>
          <form onSubmit={add} className="mt-3 grid gap-3 sm:grid-cols-2">
            <Input required maxLength={200} aria-label="Company name" placeholder="Company name" value={form.company} onChange={(e) => setForm({ ...form, company: e.target.value })} />
            <select aria-label="Platform" className="h-9 rounded-lg border border-input bg-card px-3" value={form.provider} onChange={(e) => setForm({ ...form, provider: e.target.value })}>
              {PLATFORMS.map(([value, label]) => (
                <option key={value} value={value}>{label}</option>
              ))}
            </select>
            <Input required maxLength={180} aria-label="Board identifier" placeholder={boardHint(form.provider)} value={form.boardId} onChange={(e) => setForm({ ...form, boardId: e.target.value })} />
            <Input type="url" aria-label="Careers page URL" placeholder="Careers page URL" value={form.careersUrl} onChange={(e) => setForm({ ...form, careersUrl: e.target.value })} />
            <Input type="url" aria-label="Company website" placeholder="Company website" value={form.website} onChange={(e) => setForm({ ...form, website: e.target.value })} />
            <Input maxLength={120} aria-label="Industry" placeholder="Industry" value={form.industry} onChange={(e) => setForm({ ...form, industry: e.target.value })} />
            <div className="sm:col-span-2">
              <Button type="submit" disabled={pending === "add"}>Add source</Button>
              <span className="ml-3 text-muted-foreground">Only listings in India, or remote roles open to India, are kept. For a feed, enter the feed&apos;s name as the company.</span>
            </div>
          </form>
        </details>

        {loading ? <p className="text-sm text-muted-foreground">Loading sources…</p> : null}
        {!loading && sources.length === 0 ? <p className="text-sm text-muted-foreground">No sources are configured.</p> : null}
        {sources.map((source) => (
          <SourceRow key={source.id} source={source} busy={pending === source.id} run={run} />
        ))}
      </CardContent>
    </Card>
  );
}

function SourceRow({ source, busy, run }: {
  source: SourceHealth;
  busy: boolean;
  run: (key: string, action: () => Promise<string>) => Promise<void>;
}) {
  const [note, setNote] = useState(source.policyNote ?? "");
  const [audit, setAudit] = useState<SourceAudit[] | null>(null);
  const state = sourceState(source);
  const last = source.lastRun;
  const blocker = syncBlocker(source);
  const syncing = isSyncing(source);

  const act = (action: () => Promise<string>) => void run(source.id, action);
  const decide = (decision: "APPROVED" | "REJECTED") =>
    act(async () => {
      await reviewSource(source.id, decision, note);
      return decision === "APPROVED" ? `${source.company} approved.` : `${source.company} rejected.`;
    });

  return (
    <div className="space-y-3 rounded-lg border p-3 text-sm">
      <div className="flex flex-wrap items-start justify-between gap-3">
        <div className="space-y-1">
          <p className="font-medium">{source.company} · {source.provider} · {source.boardId}</p>
          <p className={needsAttention(state) ? "text-destructive" : "text-muted-foreground"}>
            {state}
            {source.consecutiveFailures > 0 ? ` (${source.consecutiveFailures} failed run${source.consecutiveFailures === 1 ? "" : "s"} in a row)` : ""}
            {source.lastError ? `: ${source.lastError}` : ""}
          </p>
          <p className="text-muted-foreground">
            {source.activeJobs} active listings · {source.jobsAddedLast7Days} new this week · last successful sync {when(source.lastSuccessfulRunAt)}
            {source.nextSyncAt ? ` · next sync ${when(source.nextSyncAt)}` : ""}
          </p>
          {last ? (
            <p className="text-muted-foreground">
              Last run {last.status.toLowerCase()}: {last.discovered} fetched, {last.created} new, {last.updated} updated, {last.closed} closed,{" "}
              {last.skipped} skipped, {last.failed} failed, {last.rateLimitResponses} rate-limit responses
              {last.durationMs === null ? "" : `, ${(last.durationMs / 1000).toFixed(1)}s`}
            </p>
          ) : null}
          <p className="text-muted-foreground">
            Board check {source.verificationStatus.toLowerCase()}
            {source.lastVerifiedAt ? ` on ${when(source.lastVerifiedAt)}` : ""}
            {source.lastVerifiedCount === null ? "" : ` (${source.lastVerifiedCount} postings)`}
          </p>
          {blocker && !syncing ? <p className="text-xs text-muted-foreground">Sync unavailable: {blocker}</p> : null}
          {source.careersUrl ? <a className="link-brand" href={source.careersUrl} target="_blank" rel="noreferrer">Careers page</a> : null}
        </div>
        <div className="flex flex-wrap gap-2">
          <Button size="sm" variant="outline" disabled={busy} onClick={() => act(async () => {
            const checked = await verifySource(source.id);
            return checked.verificationStatus === "VERIFIED" ? `${source.company}: board answered.` : `${source.company}: check failed (${checked.lastError}).`;
          })}>Check board</Button>
          <Button size="sm" disabled={busy || blocker !== null} title={blocker ?? undefined} onClick={() => act(async () => {
            const result = await syncSource(source.id);
            return result.status === "RUNNING"
              ? `${source.company}: sync started. This list updates when it finishes.`
              : `${source.company}: sync ${result.status.toLowerCase()}.`;
          })}>{busy ? "Working…" : syncing ? "Syncing…" : "Sync now"}</Button>
          <Button size="sm" variant={source.enabled ? "destructive" : "outline"} disabled={busy} onClick={() => act(async () => {
            await (source.enabled ? disableSource(source.id) : enableSource(source.id));
            return `${source.company} ${source.enabled ? "disabled" : "enabled"}.`;
          })}>{source.enabled ? "Disable" : "Enable"}</Button>
        </div>
      </div>
      <details>
        <summary className="cursor-pointer font-medium">Policy review: {source.policyStatus.toLowerCase()}</summary>
        <div className="mt-2 space-y-2">
          <Textarea rows={3} maxLength={2000} aria-label={`Review note for ${source.company}`} placeholder="Which terms did you read, on what date, and what do they allow?" value={note} onChange={(e) => setNote(e.target.value)} />
          <div className="flex gap-2">
            <Button size="sm" disabled={busy || note.trim().length < 20} onClick={() => decide("APPROVED")}>Approve</Button>
            <Button size="sm" variant="outline" disabled={busy} onClick={() => decide("REJECTED")}>Reject</Button>
          </div>
        </div>
      </details>
      <button type="button" className="text-xs text-muted-foreground underline" onClick={() => void (audit ? Promise.resolve(setAudit(null)) : sourceAudit(source.id).then(setAudit).catch(() => setAudit([])))}>
        {audit ? "Hide history" : "Show history"}
      </button>
      {audit ? (
        <ul className="space-y-1 text-xs text-muted-foreground">
          {audit.map((entry) => (
            <li key={`${entry.createdAt}-${entry.action}`}>{when(entry.createdAt)} · {entry.actor} · {entry.action.replaceAll("_", " ").toLowerCase()}{entry.detail ? ` · ${entry.detail}` : ""}</li>
          ))}
        </ul>
      ) : null}
    </div>
  );
}
