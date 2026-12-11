"use client";

import Link from "next/link";
import { usePathname, useRouter, useSearchParams } from "next/navigation";
import { useCallback, useEffect, useRef, useState, useSyncExternalStore } from "react";
import { RefreshCwIcon, SearchIcon, SendIcon } from "lucide-react";
import { toast } from "sonner";

import { ErrorState } from "@/components/common/error-state";
import { PageHeader } from "@/components/common/page-header";
import { MatchCard, MatchCardSkeleton } from "@/components/matches/match-card";
import { MatchFilters } from "@/components/matches/match-filters";
import { OnboardingChecklist } from "@/components/matches/onboarding-checklist";
import { StylePicker, type StyleChoice } from "@/components/outreach/style-picker";
import { Button } from "@/components/ui/button";
import { saveJob, unsaveJob } from "@/lib/career-api";
import { creditStore } from "@/lib/credits-api";
import { BATCH_MAX, batchSummary, draftActionLabel, queueDrafts } from "@/lib/outreach-api";
import {
  activeFilters, appendPage, applyChange, EMPTY_FILTERS, getMatches, hideMatch, refreshMatches, saveMatches, tabFromParam,
  tabParam, TOP_CHOICES, topIds, unhideMatch,
  type MatchCard as Card, type MatchChange, type MatchCounts, type MatchFilters as Filters, type MatchSort, type MatchStatus,
  type MatchTab,
} from "@/lib/matches-api";
import { cn } from "@/lib/utils";

const TABS: { tab: MatchTab; label: string; count: keyof MatchCounts }[] = [
  { tab: "MATCHES", label: "Matches", count: "matches" },
  { tab: "SAVED", label: "Saved", count: "saved" },
  { tab: "HIDDEN", label: "Hidden", count: "hidden" },
];
const NO_COUNTS: MatchCounts = { matches: 0, saved: 0, hidden: 0 };

function EmptyState({ title, description, action }: { title: string; description: string; action?: React.ReactNode }) {
  return (
    <div className="rounded-xl border border-dashed p-8 text-center">
      <h2 className="font-semibold">{title}</h2>
      <p className="mx-auto mt-1 max-w-md text-sm text-muted-foreground">{description}</p>
      {action ? <div className="mt-4 flex justify-center gap-2">{action}</div> : null}
    </div>
  );
}

export function ApplyJobs() {
  const router = useRouter();
  const pathname = usePathname();
  const tab = tabFromParam(useSearchParams().get("tab"));

  const [filters, setFilters] = useState<Filters>(EMPTY_FILTERS);
  const [query, setQuery] = useState<Filters>(EMPTY_FILTERS);
  const [sort, setSort] = useState<MatchSort>("BEST");
  const [items, setItems] = useState<Card[]>([]);
  const [cursor, setCursor] = useState<string | null>(null);
  const [counts, setCounts] = useState<MatchCounts>(NO_COUNTS);
  const [status, setStatus] = useState<MatchStatus | null>(null);
  const [loading, setLoading] = useState(true);
  const [loadingMore, setLoadingMore] = useState(false);
  const [error, setError] = useState("");
  const [reload, setReload] = useState(0);
  const [pending, setPending] = useState<Set<string>>(new Set());
  const [selected, setSelected] = useState<Set<string>>(new Set());
  const [top, setTop] = useState<number>(TOP_CHOICES[1]);
  const [busy, setBusy] = useState(false);
  const [picking, setPicking] = useState(false);
  const credits = useSyncExternalStore(creditStore.subscribe, creditStore.getSnapshot, creditStore.getServerSnapshot);
  const request = useRef(0);
  const sentinel = useRef<HTMLDivElement>(null);

  // Typing waits a moment so each key doesn't send a request.
  useEffect(() => {
    const timer = setTimeout(() => setQuery(filters), 300);
    return () => clearTimeout(timer);
  }, [filters]);

  useEffect(() => {
    const current = ++request.current;
    const timer = setTimeout(() => {
      setLoading(true);
      setError("");
      setSelected(new Set());
      getMatches(tab, query, sort, null)
        .then((page) => {
          if (current !== request.current) return;
          setItems(page.items);
          setCursor(page.nextCursor);
          setCounts(page.counts);
          setStatus(page.status);
        })
        .catch((problem: unknown) => {
          if (current === request.current) setError(problem instanceof Error ? problem.message : "Couldn't load your matches.");
        })
        .finally(() => { if (current === request.current) setLoading(false); });
    }, 0);
    return () => clearTimeout(timer);
  }, [tab, query, sort, reload]);

  const loadMore = useCallback(async () => {
    if (!cursor || loadingMore || loading) return;
    const current = request.current;
    setLoadingMore(true);
    try {
      const page = await getMatches(tab, query, sort, cursor);
      if (current !== request.current) return;
      setItems((existing) => appendPage(existing, page.items));
      setCursor(page.nextCursor);
      setCounts(page.counts);
    } catch (problem) {
      toast.error(problem instanceof Error ? problem.message : "Couldn't load more listings.");
    } finally {
      setLoadingMore(false);
    }
  }, [cursor, loadingMore, loading, tab, query, sort]);

  // The next page loads as the end of the list scrolls into view; the button below does the same by hand.
  const loadMoreRef = useRef(loadMore);
  useEffect(() => { loadMoreRef.current = loadMore; }, [loadMore]);
  useEffect(() => {
    const node = sentinel.current;
    if (!node) return;
    const observer = new IntersectionObserver((entries) => {
      if (entries.some((entry) => entry.isIntersecting)) void loadMoreRef.current();
    }, { rootMargin: "400px" });
    observer.observe(node);
    return () => observer.disconnect();
  }, []);

  function switchTab(next: MatchTab) {
    if (next === tab) return;
    router.replace(`${pathname}${tabParam(next)}`, { scroll: false });
  }

  async function change(card: Card, kind: MatchChange) {
    const before = { items, counts };
    const after = applyChange(tab, items, counts, card.id, kind);
    setItems(after.items);
    setCounts(after.counts);
    setPending((current) => new Set(current).add(card.id));
    try {
      if (kind === "save") await saveJob(card.id);
      if (kind === "unsave") await unsaveJob(card.id);
      if (kind === "hide") await hideMatch(card.id);
      if (kind === "unhide") await unhideMatch(card.id);
      if (kind === "hide") {
        toast(`Hidden: ${card.title}`, { action: { label: "Undo", onClick: () => void undoHide(card) } });
      }
    } catch (problem) {
      setItems(before.items);
      setCounts(before.counts);
      toast.error(problem instanceof Error ? problem.message : "That change wasn't saved. Try again.");
    } finally {
      setPending((current) => { const next = new Set(current); next.delete(card.id); return next; });
    }
  }

  async function undoHide(card: Card) {
    try {
      await unhideMatch(card.id);
      setReload((value) => value + 1);
    } catch {
      toast.error("Couldn't undo. The listing is in Hidden.");
    }
  }

  async function saveSelected() {
    const ids = [...selected];
    if (ids.length === 0) return;
    setBusy(true);
    try {
      const result = await saveMatches(ids);
      setItems((current) => current.map((item) => (selected.has(item.id) ? { ...item, saved: true } : item)));
      setCounts((current) => ({ ...current, saved: current.saved + result.saved }));
      setSelected(new Set());
      toast.success(result.saved === 1 ? "Saved 1 job" : `Saved ${result.saved} jobs`);
    } catch (problem) {
      toast.error(problem instanceof Error ? problem.message : "Couldn't save the selected jobs.");
    } finally {
      setBusy(false);
    }
  }

  /** Queues one email per selected job; the picker shows any error itself and stays open. */
  async function draftSelected(choice: StyleChoice) {
    const ids = [...selected];
    const batch = await queueDrafts(ids, choice.style, choice.useAi, choice.consent);
    void creditStore.refresh();
    setSelected(new Set());
    const message = batchSummary(batch);
    const view = { label: "View emails", onClick: () => router.push("/outreach?filter=IN_PROGRESS") };
    if (batch.queued.length > 0) toast.success(message, { action: view });
    else toast.warning(message);
  }

  async function refresh() {
    setBusy(true);
    try {
      await refreshMatches();
      setReload((value) => value + 1);
      toast.success("Matches are up to date");
    } catch (problem) {
      toast.error(problem instanceof Error ? problem.message : "Couldn't check for new matches.");
    } finally {
      setBusy(false);
    }
  }

  const filtered = activeFilters(query) > 0;
  const toggle = (id: string, on: boolean) => setSelected((current) => {
    const next = new Set(current);
    if (on) next.add(id); else next.delete(id);
    return next;
  });

  return (
    <div className="space-y-5">
      <PageHeader eyebrow="Apply Jobs" title="Your matches"
        description="Listings ranked against your confirmed CV and the job titles you want. A score is an estimate from what the listing states, not a prediction of selection."
        actions={<>
          <Button variant="outline" onClick={() => void refresh()} disabled={busy}><RefreshCwIcon aria-hidden="true" className={cn(busy && "animate-spin")} />Refresh</Button>
          <Button asChild variant="outline"><Link href="/jobs/search"><SearchIcon aria-hidden="true" />Search all jobs</Link></Button>
        </>} />

      <OnboardingChecklist />

      <div role="tablist" aria-label="Job lists" className="flex gap-1 border-b">
        {TABS.map((entry) => (
          <button key={entry.tab} role="tab" type="button" aria-selected={tab === entry.tab} onClick={() => switchTab(entry.tab)}
            className={cn("-mb-px border-b-2 px-3 py-2 text-sm font-medium transition-colors",
              tab === entry.tab ? "border-brand text-foreground" : "border-transparent text-muted-foreground hover:text-foreground")}>
            {entry.label} <span className="ml-1 rounded-full bg-muted px-1.5 py-0.5 text-xs tabular-nums">{loading && !status ? "…" : counts[entry.count]}</span>
          </button>
        ))}
      </div>

      <MatchFilters filters={filters} sort={sort} showSort={tab === "MATCHES"} onChange={setFilters} onSort={setSort}
        onClear={() => { setFilters(EMPTY_FILTERS); setQuery(EMPTY_FILTERS); }} />

      {tab === "MATCHES" && items.length > 0 ? (
        <div className="flex flex-wrap items-center gap-2 rounded-lg bg-muted/40 px-3 py-2 text-sm">
          <label className="flex items-center gap-2">
            <span>Select top</span>
            <select className="h-8 rounded-md border border-input bg-background px-2 text-sm" value={top}
              onChange={(event) => setTop(Number(event.target.value))} aria-label="How many top matches to select">
              {TOP_CHOICES.map((choice) => <option key={choice} value={choice}>{choice}</option>)}
            </select>
          </label>
          <Button size="sm" variant="outline" onClick={() => setSelected(new Set(topIds(items, top)))}>Select</Button>
          {selected.size > 0 ? (
            <>
              <span className="text-muted-foreground" role="status">{selected.size} selected</span>
              <Button size="sm" variant="outline" onClick={() => void saveSelected()} disabled={busy}>Save {selected.size}</Button>
              <Button size="sm" variant="ghost" onClick={() => setSelected(new Set())}>Clear</Button>
              <Button size="sm" className="ml-auto" onClick={() => { setPicking(true); void creditStore.refresh(30_000); }} disabled={busy || selected.size > BATCH_MAX}>
                <SendIcon aria-hidden="true" />{draftActionLabel(selected.size)}
              </Button>
            </>
          ) : (
            <span className="ml-auto text-xs text-muted-foreground">Select jobs to draft an email for each.</span>
          )}
          {selected.size > BATCH_MAX ? <span className="w-full text-xs text-muted-foreground">Draft up to {BATCH_MAX} at a time.</span> : null}
        </div>
      ) : null}

      <StylePicker open={picking} onOpenChange={setPicking} count={selected.size}
        available={credits.summary ? credits.summary.available : null} onConfirm={draftSelected} />

      {error ? <ErrorState title="Your matches could not be loaded" description={error}
        retry={<Button variant="outline" onClick={() => setReload((value) => value + 1)}>Try again</Button>} /> : null}

      {loading ? (
        <div className="space-y-3" aria-busy="true" aria-label="Loading listings">
          <MatchCardSkeleton /><MatchCardSkeleton /><MatchCardSkeleton />
        </div>
      ) : !error && items.length === 0 ? (
        <Empty tab={tab} status={status} filtered={filtered} onClear={() => { setFilters(EMPTY_FILTERS); setQuery(EMPTY_FILTERS); }} />
      ) : (
        <div className="space-y-3">
          {items.map((card) => (
            <MatchCard key={card.id} card={card} selectable={tab === "MATCHES"} selected={selected.has(card.id)}
              pending={pending.has(card.id)} onSelect={(on) => toggle(card.id, on)} onChange={(kind) => void change(card, kind)} />
          ))}
        </div>
      )}

      <div ref={sentinel} aria-hidden="true" />
      {cursor && !loading ? (
        <div className="flex justify-center">
          <Button variant="outline" onClick={() => void loadMore()} disabled={loadingMore}>{loadingMore ? "Loading…" : "Load more"}</Button>
        </div>
      ) : null}
    </div>
  );
}

function Empty({ tab, status, filtered, onClear }: { tab: MatchTab; status: MatchStatus | null; filtered: boolean; onClear: () => void }) {
  if (filtered) {
    return <EmptyState title="Nothing matches these filters" description="Remove a filter or try a broader role or place."
      action={<Button variant="outline" onClick={onClear}>Clear filters</Button>} />;
  }
  if (tab === "SAVED") {
    return <EmptyState title="Nothing saved yet" description="Save a match to keep it here, even after the listing closes." />;
  }
  if (tab === "HIDDEN") {
    return <EmptyState title="Nothing hidden" description="Listings you hide leave Matches and wait here in case you change your mind." />;
  }
  if (status && !status.hasSkills) {
    return <EmptyState title="Confirm your CV to see matches" description="Matches compare listings with the skills and experience you confirm from your CV."
      action={<Button asChild><Link href="/resume">Go to your CV</Link></Button>} />;
  }
  if (status && !status.hasTargetTitles) {
    return <EmptyState title="Add the job titles you want" description="Titles keep Matches to the roles you're after. Add them in your matching profile."
      action={<Button asChild><Link href="/resume#matching-profile">Edit matching profile</Link></Button>} />;
  }
  return <EmptyState title="No matches yet" description="Lumio checks new listings after every sync. You can also search every listing yourself."
    action={<Button asChild variant="outline"><Link href="/jobs/search">Search all jobs</Link></Button>} />;
}
