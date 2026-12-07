"use client";

import Link from "next/link";
import { usePathname, useRouter, useSearchParams } from "next/navigation";
import { useCallback, useEffect, useRef, useState } from "react";
import { toast } from "sonner";

import { ErrorState } from "@/components/common/error-state";
import { PageHeader } from "@/components/common/page-header";
import { EmailDraftCard, type Run } from "@/components/outreach/email-draft-card";
import { OtherDrafts } from "@/components/outreach/other-drafts";
import { Button } from "@/components/ui/button";
import { Skeleton } from "@/components/ui/skeleton";
import { outreachOptions, searchJobs, type Job, type OutreachOptions } from "@/lib/career-api";
import { creditStore } from "@/lib/credits-api";
import {
  applyDelta, filterCounts, filterFromParam, FILTERS, getStyles, inFilter, listDrafts, openDraftStream, upsertDraft,
  type DraftFilter, type OutreachDraft, type StyleInfo,
} from "@/lib/outreach-api";
import { cn } from "@/lib/utils";

const EMPTY: Record<DraftFilter, { title: string; description: string }> = {
  ALL: {
    title: "No emails yet",
    description: "Select jobs on Apply Jobs and choose Draft outreach. Lumio looks for a hiring address the employer published and writes each email from your confirmed CV.",
  },
  READY: { title: "Nothing ready yet", description: "Emails appear here once they have an address and their text is checked." },
  NEEDS_YOU: { title: "Nothing needs you", description: "When Lumio can't find a published address, the email waits here for you to add one." },
  IN_PROGRESS: { title: "Nothing in progress", description: "Emails being written show their progress here." },
  CLOSED: { title: "Nothing closed", description: "Emails you mark as sent or close move here." },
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

/** The candidate's emails, grouped by what they need, updated live while Lumio works on them. */
export function DraftsBoard() {
  const router = useRouter();
  const pathname = usePathname();
  const filter = filterFromParam(useSearchParams().get("filter"));

  const [drafts, setDrafts] = useState<OutreachDraft[]>([]);
  const [live, setLive] = useState<Record<string, string>>({});
  const [styles, setStyles] = useState<StyleInfo[]>([]);
  const [options, setOptions] = useState<OutreachOptions | null>(null);
  const [jobs, setJobs] = useState<Job[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");
  const [busy, setBusy] = useState<Set<string>>(new Set());
  const known = useRef<Map<string, OutreachDraft>>(new Map());

  useEffect(() => {
    known.current = new Map(drafts.map((draft) => [draft.id, draft]));
  }, [drafts]);

  const load = useCallback(async () => {
    try {
      const [saved, catalog, ai, available] = await Promise.all([
        listDrafts(), getStyles(), outreachOptions().catch(() => null),
        searchJobs({ sort: "BEST_MATCH", size: 50 }).catch(() => ({ items: [] as Job[] })),
      ]);
      setDrafts(saved);
      setStyles(catalog.styles);
      setOptions(ai);
      setJobs(available.items);
      setError("");
    } catch (problem) {
      setError(problem instanceof Error ? problem.message : "Couldn't load your emails.");
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    const timer = setTimeout(() => void load(), 0);
    return () => clearTimeout(timer);
  }, [load]);

  // Progress and finished emails arrive as they happen; the credit balance is reloaded when one settles.
  useEffect(() => openDraftStream({
    onDraft: (draft) => {
      const before = known.current.get(draft.id);
      if (before?.group === "IN_PROGRESS" && draft.group !== "IN_PROGRESS") void creditStore.refresh();
      setDrafts((current) => upsertDraft(current, draft));
      if (draft.status !== "DRAFTING") setLive((current) => applyDelta(current, { id: draft.id, text: "", reset: true }));
    },
    onDelta: (delta) => setLive((current) => applyDelta(current, delta)),
    onReconnect: () => void load(),
  }), [load]);

  const runFor = useCallback((id: string): Run => async (action, done) => {
    setBusy((current) => new Set(current).add(id));
    try {
      const result = await action();
      if (result) setDrafts((current) => upsertDraft(current, result));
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
  const shown = styled.filter((draft) => inFilter(draft, filter));

  function choose(next: DraftFilter) {
    router.replace(next === "ALL" ? pathname : `${pathname}?filter=${next}`, { scroll: false });
  }

  return (
    <div className="space-y-6">
      <PageHeader eyebrow="Outreach" title="Your emails"
        description="Lumio writes each email from your confirmed CV and sends it to a hiring address the employer published. Nothing is sent for you: open it in your mail app or copy it."
        actions={<Button asChild variant="outline"><Link href="/jobs">Choose jobs to draft</Link></Button>} />

      {error ? <ErrorState title="Your emails could not be loaded" description={error}
        retry={<Button variant="outline" onClick={() => { setLoading(true); void load(); }}>Try again</Button>} /> : null}

      <div role="group" aria-label="Show emails" className="flex flex-wrap gap-2">
        {FILTERS.map((entry) => (
          <button key={entry.filter} type="button" aria-pressed={filter === entry.filter} onClick={() => choose(entry.filter)}
            className={cn("rounded-full border px-3 py-1 text-sm transition-colors",
              filter === entry.filter ? "border-brand bg-brand/10 text-foreground" : "text-muted-foreground hover:bg-muted hover:text-foreground")}>
            {entry.label} <span className="ml-1 tabular-nums text-xs">{loading ? "…" : counts[entry.filter]}</span>
          </button>
        ))}
      </div>

      {loading ? (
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
            <EmailDraftCard key={draft.id} draft={draft} live={live[draft.id]} styles={styles} options={options}
              pending={busy.has(draft.id)} run={runFor(draft.id)} />
          ))}
        </div>
      )}

      {loading ? null : <OtherDrafts drafts={other} jobs={jobs} options={options} pending={busy.has("other")} run={runFor("other")} />}
    </div>
  );
}
