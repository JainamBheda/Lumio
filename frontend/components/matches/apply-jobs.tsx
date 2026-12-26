"use client";

import Link from "next/link";
import { usePathname, useRouter, useSearchParams } from "next/navigation";
import { useCallback, useEffect, useRef, useState, useSyncExternalStore } from "react";
import { RefreshCwIcon, SearchIcon } from "lucide-react";
import { toast } from "sonner";

import { ErrorState } from "@/components/common/error-state";
import { PageHeader } from "@/components/common/page-header";
import { MatchCard, MatchCardSkeleton } from "@/components/matches/match-card";
import { MatchFilters } from "@/components/matches/match-filters";
import { OnboardingChecklist } from "@/components/matches/onboarding-checklist";
import { AutoApplyNote, draftOne, lookAhead, showQueued } from "@/components/outreach/auto-apply";
import { StylePicker, type StyleChoice } from "@/components/outreach/style-picker";
import { Button } from "@/components/ui/button";
import { saveJob, unsaveJob } from "@/lib/career-api";
import { creditStore } from "@/lib/credits-api";
import {
  appliedJobs, batchSummary, emailOffer, getDraftedJobs, queueDrafts, type DraftedJob,
} from "@/lib/outreach-api";
import { pageCache } from "@/lib/page-cache";
import {
  activeFilters, appendPage, applyChange, clearedFilters, EMPTY_FILTERS, getMatches, getTopMatches, hideMatch, levelNotice,
  matchesQuery, PAGE_SIZE,
  refreshMatches, tabFromParam, tabParam, TOP_MATCHES, topMatchesToApply, unhideMatch, unknownTitlesNotice,
  type LevelChoice, type MatchCard as Card, type MatchChange, type MatchCounts, type MatchFilters as Filters, type MatchSort,
  type MatchPage, type MatchStatus, type MatchTab,
} from "@/lib/matches-api";
import { cn } from "@/lib/utils";

const TABS: { tab: MatchTab; label: string; count: keyof MatchCounts }[] = [
  { tab: "MATCHES", label: "Matches", count: "matches" },
  { tab: "SAVED", label: "Saved", count: "saved" },
  { tab: "HIDDEN", label: "Hidden", count: "hidden" },
];
const NO_COUNTS: MatchCounts = { matches: 0, saved: 0, hidden: 0 };

/** The filters as they were left, so coming back to the page finds them unchanged. */
type Choices = { filters: Filters; sort: MatchSort };
const CHOICES = "matches-choices";
/** Everything loaded so far for one tab, set of filters and order. */
type Shown = { key: string; tab: MatchTab; page: MatchPage };
const listKey = (tab: MatchTab, filters: Filters, sort: MatchSort) => `matches:${matchesQuery(tab, filters, sort, null)}`;
/** A list scrolled past its first page is left as it was for this long, so the candidate doesn't lose their place. */
const KEEP_MS = 5 * 60_000;
/** While newer matches are being worked out, the list is read again this often, this many times. */
const UPDATE_MS = 4_000;
const UPDATES = 5;

/** What the email style sheet is open for: Auto Apply on one job, or the best matches from Get started. */
type Picking = { mode: "single"; card: Card } | { mode: "top"; ids: string[]; cards: Card[] };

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

  const [filters, setFilters] = useState<Filters>(() => pageCache.get<Choices>(CHOICES)?.filters ?? EMPTY_FILTERS);
  const [query, setQuery] = useState<Filters>(filters);
  const [sort, setSort] = useState<MatchSort>(() => pageCache.get<Choices>(CHOICES)?.sort ?? "BEST");
  const [shown, setShown] = useState<Shown | null>(null);
  const [failure, setFailure] = useState<{ key: string; message: string } | null>(null);
  const [loadingMore, setLoadingMore] = useState(false);
  const [reload, setReload] = useState(0);
  const [pending, setPending] = useState<Set<string>>(new Set());
  const [busy, setBusy] = useState(false);
  // What the email style is being chosen for; the picker is open while it is set.
  const [picking, setPicking] = useState<Picking | null>(null);
  const [choosingTop, setChoosingTop] = useState(false);
  // Jobs that already have an email, so their card opens it instead of drafting another.
  const [drafted, setDrafted] = useState<Map<string, DraftedJob>>(() =>
    new Map((pageCache.get<DraftedJob[]>("drafted-jobs") ?? []).map((entry) => [entry.jobId, entry])));
  const [draftedLoaded, setDraftedLoaded] = useState(() => pageCache.get("drafted-jobs") !== null);
  const key = listKey(tab, query, sort);
  // The list for these filters, or while it loads the one that was there, dimmed. Skeletons only when there is neither.
  const kept = shown?.key === key ? shown.page : pageCache.get<MatchPage>(key);
  const error = failure?.key === key && !kept ? failure.message : "";
  const page = kept ?? (shown?.tab === tab && !error ? shown.page : null);
  const items = page?.items ?? [];
  const cursor = kept?.nextCursor ?? null;
  const status = page?.status ?? shown?.page.status ?? null;
  const counts = page?.counts ?? shown?.page.counts ?? NO_COUNTS;
  const loading = !page && !error;
  const refining = page !== null && !kept;
  const credits = useSyncExternalStore(creditStore.subscribe, creditStore.getSnapshot, creditStore.getServerSnapshot);
  const request = useRef(0);
  const sentinel = useRef<HTMLDivElement>(null);

  // Typing waits a moment so each key doesn't send a request; a menu choice applies at once.
  useEffect(() => {
    const timer = setTimeout(() => setQuery(filters), 300);
    return () => clearTimeout(timer);
  }, [filters]);

  useEffect(() => { pageCache.remember<Choices>(CHOICES, { filters, sort }); }, [filters, sort]);

  const show = useCallback((listed: string, listedTab: MatchTab, next: MatchPage) => {
    pageCache.remember(listed, next);
    setShown({ key: listed, tab: listedTab, page: next });
  }, [setShown]);

  const asked = useRef(0);
  useEffect(() => {
    const current = ++request.current;
    const forced = asked.current !== reload;
    asked.current = reload;
    const held = pageCache.get<MatchPage>(key);
    if (!forced && held && held.items.length > PAGE_SIZE && pageCache.age(key) < KEEP_MS) return;
    getMatches(tab, query, sort, null)
      .then((next) => {
        if (current !== request.current) return;
        show(key, tab, next);
        setFailure(null);
      })
      .catch((problem: unknown) => {
        if (current === request.current) setFailure({ key, message: problem instanceof Error ? problem.message : "Couldn't load your matches." });
      });
  }, [key, tab, query, sort, reload, show]);

  // Newer listings are being added behind the list: read it again shortly, unless the candidate has scrolled on.
  const updates = useRef(0);
  const updating = kept?.status.updating === true && kept.items.length <= PAGE_SIZE;
  useEffect(() => {
    if (!updating) { updates.current = 0; return; }
    if (updates.current >= UPDATES) return;
    const timer = setTimeout(() => {
      updates.current += 1;
      setReload((value) => value + 1);
    }, UPDATE_MS);
    return () => clearTimeout(timer);
  }, [updating, kept]);

  // Without this list a card still drafts: the server answers with the email the job already has.
  useEffect(() => {
    let live = true;
    pageCache.load("drafted-jobs", getDraftedJobs)
      .then((list) => { if (live) setDrafted(new Map(list.map((entry) => [entry.jobId, entry]))); })
      .catch(() => undefined)
      .finally(() => { if (live) setDraftedLoaded(true); });
    return () => { live = false; };
  }, []);

  const loadMore = useCallback(async () => {
    if (!cursor || loadingMore) return;
    const current = request.current;
    setLoadingMore(true);
    try {
      const next = await getMatches(tab, query, sort, cursor);
      const before = pageCache.get<MatchPage>(key);
      if (current !== request.current || before?.nextCursor !== cursor) return;
      show(key, tab, { ...next, items: appendPage(before.items, next.items) });
    } catch (problem) {
      toast.error(problem instanceof Error ? problem.message : "Couldn't load more listings.");
    } finally {
      setLoadingMore(false);
    }
  }, [cursor, loadingMore, key, tab, query, sort, show, setLoadingMore]);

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
    const before = kept;
    if (!before) return;
    // An answer already on its way was read before this change, so it would undo it on screen.
    request.current += 1;
    // The other tabs' lists have changed too: they are read again when opened.
    pageCache.forget("matches:");
    show(key, tab, { ...before, ...applyChange(tab, before.items, before.counts, card.id, kind) });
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
      show(key, tab, before);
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

  const applied = appliedJobs(drafted.values());

  /** Auto Apply: choose how the email reads, then Lumio drafts it and opens it in Outreach. Nothing is sent yet. */
  function autoApply(card: Card) {
    setPicking({ mode: "single", card });
    lookAhead([card]);
    void creditStore.refresh(30_000);
  }

  /** Picks the best matches without an email yet, as many as the step and the credits allow, then asks for a style. */
  async function applyToTop() {
    setChoosingTop(true);
    try {
      await creditStore.refresh(30_000).catch(() => undefined);
      const available = creditStore.getSnapshot().summary?.available ?? null;
      const room = Math.max(0, TOP_MATCHES - applied.size);
      const top = await getTopMatches();
      const ids = topMatchesToApply(top.items, applied, available === null ? room : Math.min(room, available));
      if (ids.length === 0) {
        toast.info(available === 0 ? "You have no credits left for new emails."
          : "No new matches to apply to right now. Pentalamp checks new listings after every sync.");
        return;
      }
      const cards = top.items.filter((card) => ids.includes(card.id));
      setPicking({ mode: "top", ids, cards });
      lookAhead(cards);
    } catch (problem) {
      toast.error(problem instanceof Error ? problem.message : "Couldn't load your best matches.");
    } finally {
      setChoosingTop(false);
    }
  }

  /**
   * Queues the emails and opens Outreach, where they are written live and wait for the candidate to send them. An
   * error (no credit left, listing gone) is shown by the picker, which stays open.
   */
  async function draftEmails(choice: StyleChoice) {
    if (!picking) return;
    if (picking.mode === "single") {
      router.push(await draftOne(picking.card, choice));
      return;
    }
    const batch = await queueDrafts(picking.ids, choice.style, choice.useAi, choice.consent);
    void creditStore.refresh();
    if (batch.queued.length === 0) throw new Error(batchSummary(batch));
    showQueued(batch, picking.cards, choice);
    toast.success(batchSummary(batch), { description: "Review each email in Outreach. Nothing is sent until you click Send." });
    router.push("/outreach");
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
  const emailOnly = query.email === "WITH_EMAIL" && activeFilters(query) === 1;
  const apply = (next: Filters) => { setFilters(next); setQuery(next); };
  const changeFilters = (next: Filters) => {
    if (next.role !== filters.role || next.location !== filters.location) setFilters(next);
    else apply(next);
  };
  const clearFilters = () => apply(clearedFilters(filters));
  const showLevel = (level: LevelChoice) => apply({ ...filters, level });
  const notice = levelNotice(tab, query.level, status);

  return (
    <div className="space-y-4">
      <PageHeader title="Your matches"
        actions={<>
          <Button variant="ghost" onClick={() => void refresh()} disabled={busy}><RefreshCwIcon aria-hidden="true" className={cn(busy && "animate-spin")} />Refresh</Button>
          <Button asChild variant="outline"><Link href="/jobs/search"><SearchIcon aria-hidden="true" />Search all jobs</Link></Button>
        </>} />

      <OnboardingChecklist applied={applied.size} appliedLoaded={draftedLoaded} applying={choosingTop}
        credits={credits.summary ? credits.summary.available : null} onApply={() => void applyToTop()} />

      <div role="tablist" aria-label="Job lists" className="flex gap-1 border-b">
        {TABS.map((entry) => (
          <button key={entry.tab} role="tab" type="button" aria-selected={tab === entry.tab} onClick={() => switchTab(entry.tab)}
            className={cn("-mb-px border-b-2 px-3 py-2 text-sm font-medium transition-colors",
              tab === entry.tab ? "border-brand text-foreground" : "border-transparent text-muted-foreground hover:text-foreground")}>
            {entry.label} <span className={cn("ml-1 rounded-full px-1.5 py-0.5 text-xs tabular-nums", tab === entry.tab ? "bg-foreground text-background" : "bg-muted")}>{status ? counts[entry.count] : "…"}</span>
          </button>
        ))}
      </div>

      <MatchFilters tab={tab} status={status} filters={filters} sort={sort} onChange={changeFilters} onSort={setSort}
        onClear={clearFilters} />

      {notice && items.length > 0 ? (
        <p className="text-sm text-muted-foreground">
          {notice.text}{" "}
          <Button type="button" variant="link" className="h-auto p-0" onClick={() => showLevel(notice.level)}>{notice.action}</Button>
        </p>
      ) : null}

      <StylePicker open={picking !== null} onOpenChange={(open) => { if (!open) setPicking(null); }}
        count={picking?.mode === "top" ? picking.ids.length : 1}
        available={credits.summary ? credits.summary.available : null} onConfirm={draftEmails}
        title={picking?.mode === "top" ? `Apply to your top ${plural(picking.ids.length, "match", "matches")}` : "Auto Apply"}
        confirmLabel={picking?.mode === "top" ? `Draft ${plural(picking.ids.length, "email", "emails")}` : "Auto Apply"}
        note={picking ? <PickerNote picking={picking} /> : null} />

      {error ? <ErrorState title="Your matches could not be loaded" description={error}
        retry={<Button variant="outline" onClick={() => setReload((value) => value + 1)}>Try again</Button>} /> : null}

      {loading ? (
        <div className="space-y-3" aria-busy="true" aria-label="Loading listings">
          <MatchCardSkeleton /><MatchCardSkeleton /><MatchCardSkeleton />
        </div>
      ) : !error && items.length === 0 ? (
        <Empty tab={tab} status={status} filtered={filtered} emailOnly={emailOnly} onClear={clearFilters}
          aboveLevel={query.level === "" && tab === "MATCHES" ? status?.aboveLevel ?? 0 : 0} onEveryLevel={() => showLevel("ANY")} />
      ) : (
        <div className={cn("space-y-3 transition-opacity", refining && "opacity-50")} aria-busy={refining}>
          {items.map((card) => (
            <MatchCard key={card.id} card={card} email={emailOffer(card, drafted.get(card.id))} pending={refining || pending.has(card.id)}
              onAutoApply={() => autoApply(card)} onChange={(kind) => void change(card, kind)} />
          ))}
        </div>
      )}

      <div ref={sentinel} aria-hidden="true" />
      {cursor ? (
        <div className="flex justify-center">
          <Button variant="outline" onClick={() => void loadMore()} disabled={loadingMore}>{loadingMore ? "Loading…" : "Load more"}</Button>
        </div>
      ) : null}
    </div>
  );
}

const plural = (count: number, one: string, many: string) => `${count} ${count === 1 ? one : many}`;

/** What Auto Apply or the top-matches step is about to do, shown above the styles. */
function PickerNote({ picking }: { picking: Picking }) {
  if (picking.mode === "top") {
    return (
      <p>Pentalamp drafts an application email for each of your {plural(picking.ids.length, "best match", "best matches")} without
        one yet, starting with employers that publish a hiring address, and opens them in Outreach for you to review and send.</p>
    );
  }
  return <AutoApplyNote job={picking.card} />;
}

function Empty({ tab, status, filtered, emailOnly, aboveLevel, onClear, onEveryLevel }: {
  tab: MatchTab; status: MatchStatus | null; filtered: boolean; emailOnly: boolean; aboveLevel: number;
  onClear: () => void; onEveryLevel: () => void;
}) {
  if (aboveLevel > 0) {
    return <EmptyState title={filtered ? "No fresher-friendly roles match these filters" : "No fresher-friendly matches yet"}
      description={`${plural(aboveLevel, "match is", "matches are")} for people with more experience. Pentalamp checks new listings after every sync.`}
      action={<>
        <Button variant="outline" onClick={onEveryLevel}>Show every level</Button>
        {filtered ? <Button variant="ghost" onClick={onClear}>Clear filters</Button> : null}
      </>} />;
  }
  if (emailOnly) {
    return <EmptyState title="No jobs with a hiring email yet"
      description="Pentalamp looks for hiring addresses employers publish, for your best matches, in the background. Check back soon, or clear the filter to see every job."
      action={<Button variant="outline" onClick={onClear}>Clear filter</Button>} />;
  }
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
  const unknown = unknownTitlesNotice(status?.unknownTitles);
  if (unknown) {
    return <EmptyState title={unknown.title} description={unknown.description}
      action={<Button asChild><Link href="/resume#matching-profile">Edit job titles</Link></Button>} />;
  }
  return <EmptyState title="No matches yet" description="Pentalamp checks new listings after every sync. You can also search every listing yourself."
    action={<Button asChild variant="outline"><Link href="/jobs/search">Search all jobs</Link></Button>} />;
}
