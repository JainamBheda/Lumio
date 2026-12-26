"use client";

import Link from "next/link";
import { useEffect, useRef, useState, type FormEvent } from "react";
import { BookmarkIcon } from "lucide-react";
import { toast } from "sonner";

import { FilterBar, FilterSelect } from "@/components/common/filter-bar";
import { ErrorState } from "@/components/common/error-state";
import { LoadingPanel } from "@/components/common/loading-panel";
import { PageHeader } from "@/components/common/page-header";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { importJob, saveJob, searchJobs, unsaveJob, type Job, type JobFilters, type JobPage } from "@/lib/career-api";
import { activeFilterCount, attribution, freshness, pageCount, sourceOptions } from "@/lib/job-search";
import { eligibilityLabel } from "@/lib/match-labels";
import { pageCache } from "@/lib/page-cache";
import { cn } from "@/lib/utils";

const PAGE_SIZE = 20;
const initialFilters: JobFilters = { query: "", location: "", employmentType: "", workMode: "", source: "", postedWithinDays: "", experienceMax: "", graduationYear: "", eligibility: "" };

type Choices = { filters: JobFilters; sort: string; page: number };
const CHOICES = "search-choices";
const listKey = (choices: Choices) => `search:${JSON.stringify(choices)}`;

export function JobBrowser() {
  const [filters, setFilters] = useState<JobFilters>(() => pageCache.get<Choices>(CHOICES)?.filters ?? initialFilters);
  const [sort, setSort] = useState(() => pageCache.get<Choices>(CHOICES)?.sort ?? "BEST_MATCH");
  const [page, setPage] = useState(() => pageCache.get<Choices>(CHOICES)?.page ?? 0);
  // What the list is asked for: the choices above, after a moment when they were typed.
  const [query, setQuery] = useState<Choices>({ filters, sort, page });
  const [shown, setShown] = useState<{ key: string; result: JobPage } | null>(null);
  const [failure, setFailure] = useState<{ key: string; message: string } | null>(null);
  const [reload, setReload] = useState(0);
  const [pending, setPending] = useState("");
  const request = useRef(0);

  const key = listKey(query);
  // This list, or while it loads the one before it, dimmed. A skeleton only when there is neither.
  const kept = shown?.key === key ? shown.result : pageCache.get<JobPage>(key);
  const result = kept ?? shown?.result ?? null;
  const loading = !kept;
  const error = failure?.key === key ? failure.message : "";

  useEffect(() => {
    pageCache.remember<Choices>(CHOICES, { filters, sort, page });
    const typed = filters.query !== query.filters.query || filters.location !== query.filters.location;
    const timer = setTimeout(() => setQuery((current) =>
      current.filters === filters && current.sort === sort && current.page === page ? current : { filters, sort, page }), typed ? 300 : 0);
    return () => clearTimeout(timer);
  }, [filters, sort, page, query]);

  useEffect(() => {
    const current = ++request.current;
    searchJobs({ ...query.filters, sort: query.sort, page: query.page, size: PAGE_SIZE })
      .then((next) => {
        if (current !== request.current) return;
        pageCache.remember(key, next);
        setShown({ key, result: next });
        setFailure(null);
      })
      .catch((problem: unknown) => {
        if (current === request.current) setFailure({ key, message: problem instanceof Error ? problem.message : "Couldn't load jobs." });
      });
  }, [key, query, reload]);

  function change(name: keyof JobFilters, value: string) {
    setFilters((current) => ({ ...current, [name]: value }));
    setPage(0);
  }

  async function toggle(job: Job) {
    setPending(job.id);
    try {
      await (job.saved ? unsaveJob(job.id) : saveJob(job.id));
      if (kept) {
        request.current += 1;
        // Saved is a tab of Apply Jobs, and other searches may show this job.
        pageCache.forget("matches:");
        pageCache.forget("search:");
        const next = { ...kept, items: kept.items.map((item) => item.id === job.id ? { ...item, saved: !item.saved } : item) };
        pageCache.remember(key, next);
        setShown({ key, result: next });
      }
    } catch (problem) {
      toast.error(problem instanceof Error ? problem.message : "Couldn't update saved job.");
    } finally {
      setPending("");
    }
  }

  const filtered = activeFilterCount(filters);
  const pages = result ? pageCount(result.total, result.size) : 1;

  return (
    <div className="space-y-4">
      <PageHeader title="Search all jobs" actions={<Button asChild variant="outline"><Link href="/jobs">Your matches</Link></Button>} />

      <FilterBar count={filtered} onClear={() => { setFilters(initialFilters); setPage(0); }} search={<>
        <Input aria-label="Search roles, skills or companies" placeholder="Role, skill or company" value={filters.query} onChange={(event) => change("query", event.target.value)} />
        <Input aria-label="Location" placeholder="City or location" value={filters.location} onChange={(event) => change("location", event.target.value)} />
      </>}>
        <FilterSelect label="Eligibility" value={filters.eligibility ?? ""} onChange={(v) => change("eligibility", v)} options={[["", "Any"], ["ELIGIBLE", "Eligible"], ["POTENTIALLY_ELIGIBLE", "Potentially eligible"], ["NOT_ELIGIBLE", "Not eligible"], ["INSUFFICIENT_DATA", "Not enough information"]]} />
        <FilterSelect label="Employment type" value={filters.employmentType ?? ""} onChange={(v) => change("employmentType", v)} options={[["", "Any"], ["FULL_TIME", "Full time"], ["INTERNSHIP", "Internship"], ["PART_TIME", "Part time"], ["CONTRACT", "Contract"], ["UNKNOWN", "Not stated"]]} />
        <FilterSelect label="Work mode" value={filters.workMode ?? ""} onChange={(v) => change("workMode", v)} options={[["", "Any"], ["ONSITE", "On-site"], ["HYBRID", "Hybrid"], ["REMOTE", "Remote"], ["UNKNOWN", "Not stated"]]} />
        <FilterSelect label="Experience asked" value={filters.experienceMax ?? ""} onChange={(v) => change("experienceMax", v)} options={[["", "Any"], ["0", "None or not stated"], ["1", "Up to 1 year"], ["3", "Up to 3 years"], ["5", "Up to 5 years"]]} />
        <FilterSelect label="Your batch" value={filters.graduationYear ?? ""} onChange={(v) => change("graduationYear", v)} options={[["", "Any"], ["2025", "2025"], ["2026", "2026"], ["2027", "2027"], ["2028", "2028"]]} />
        <FilterSelect label="Posted" value={filters.postedWithinDays ?? ""} onChange={(v) => change("postedWithinDays", v)} options={[["", "Any time"], ["1", "Past day"], ["7", "Past week"], ["30", "Past month"]]} />
        <FilterSelect label="Source" value={filters.source ?? ""} onChange={(v) => change("source", v)} options={[["", "Any"], ...sourceOptions]} />
        <FilterSelect label="Sort by" value={sort} onChange={(v) => { setSort(v); setPage(0); }} options={[["BEST_MATCH", "Best match"], ["NEWEST", "Newest"], ["VERIFIED", "Recently checked"], ["TITLE", "Title"]]} />
      </FilterBar>
      <p role="status" className="text-sm text-muted-foreground">{result && !loading ? `${result.total} ${result.total === 1 ? "job" : "jobs"}` : "Searching…"}{!loading && result?.truncated ? " (match order covers the newest 20,000)" : ""}</p>

      {error ? <ErrorState title="Jobs could not be loaded" description={error} retry={<Button variant="outline" onClick={() => setReload((value) => value + 1)}>Try again</Button>} /> : null}
      {error ? null : !result ? <LoadingPanel /> : result.items.length === 0 && !loading ? (
        <Card><CardHeader>
          <CardTitle>{filtered ? "No jobs match these filters" : "No jobs yet"}</CardTitle>
          <CardDescription>{filtered ? "Remove a filter or search for something broader." : "We have no listings to show yet. You can add a job link you found elsewhere below."}</CardDescription>
        </CardHeader></Card>
      ) : (
        <ul className={cn("divide-y rounded-xl border bg-card transition-opacity", loading && "opacity-50")} aria-busy={loading}>
          {result.items.map((job) => {
            const state = freshness(job);
            return (
              <li key={job.id} className="flex gap-3 p-4 transition-colors hover:bg-muted/40">
                <div className="min-w-0 flex-1 space-y-1">
                  <h2 className="font-medium"><Link className="decoration-pumpkin decoration-2 underline-offset-4 hover:underline" href={`/jobs/${job.id}`}>{job.title}</Link></h2>
                  <p className="text-sm text-muted-foreground">{[job.company, job.location, job.employmentType === "UNKNOWN" ? "" : job.employmentType.replaceAll("_", " ").toLowerCase()].filter(Boolean).join(" · ")}</p>
                  <p className="text-sm">{[job.compatibilityScore === null ? "" : `${job.compatibilityScore}% match`, eligibilityLabel(job.eligibility)].filter(Boolean).join(" · ")}</p>
                  <p className={`text-xs ${state.reliable ? "text-muted-foreground" : "text-warning"}`}>{state.label} · {attribution(job).credit} · <a className="underline" href={attribution(job).href} target="_blank" rel="noreferrer">{attribution(job).linkLabel}</a></p>
                </div>
                <Button size="sm" variant={job.saved ? "secondary" : "outline"} disabled={pending === job.id} onClick={() => void toggle(job)} aria-pressed={job.saved} aria-label={`${job.saved ? "Remove saved" : "Save"} ${job.title}`}>
                  <BookmarkIcon aria-hidden="true" className={job.saved ? "animate-pop fill-primary text-primary" : undefined} /><span className="hidden sm:inline">{job.saved ? "Saved" : "Save"}</span>
                </Button>
              </li>
            );
          })}
        </ul>
      )}

      {result && pages > 1 ? (
        <nav aria-label="Result pages" className="flex items-center justify-center gap-3 text-sm">
          <Button size="sm" variant="outline" disabled={page === 0 || loading} onClick={() => setPage(page - 1)}>Previous</Button>
          <span>Page {page + 1} of {pages}</span>
          <Button size="sm" variant="outline" disabled={page + 1 >= pages || loading} onClick={() => setPage(page + 1)}>Next</Button>
        </nav>
      ) : null}

      <ImportJob onAdded={() => { pageCache.forget("search:"); setReload((value) => value + 1); }} />
    </div>
  );
}

const emptyImport = { url: "", title: "", company: "", location: "", description: "" };

function ImportJob({ onAdded }: { onAdded: () => void }) {
  const [values, setValues] = useState(emptyImport);
  const [message, setMessage] = useState("");
  const [pending, setPending] = useState(false);

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setPending(true);
    setMessage("");
    try {
      await importJob(values);
      setValues(emptyImport);
      setMessage("Added to your private workspace. Pentalamp did not fetch the page.");
      onAdded();
    } catch (problem) {
      setMessage(problem instanceof Error ? problem.message : "Couldn't import this listing.");
    } finally {
      setPending(false);
    }
  }

  return (
    <Card><CardContent className="pt-6">
      <details>
        <summary className="cursor-pointer font-medium">Add a job you found elsewhere</summary>
        <p className="mt-2 text-sm text-muted-foreground">Enter the details yourself. Only you can see it.</p>
        <form onSubmit={submit} className="mt-3 grid gap-3 sm:grid-cols-2">
          <Input required type="url" maxLength={2048} aria-label="Public job listing URL" placeholder="https://company.example/jobs/role" value={values.url} onChange={(e) => setValues({ ...values, url: e.target.value })} />
          <Input required maxLength={200} aria-label="Job title" placeholder="Job title" value={values.title} onChange={(e) => setValues({ ...values, title: e.target.value })} />
          <Input required maxLength={180} aria-label="Company name" placeholder="Company" value={values.company} onChange={(e) => setValues({ ...values, company: e.target.value })} />
          <Input maxLength={200} aria-label="Job location" placeholder="Location" value={values.location} onChange={(e) => setValues({ ...values, location: e.target.value })} />
          <textarea className="min-h-20 rounded-lg border border-input bg-card p-3 text-sm sm:col-span-2" maxLength={12000} aria-label="Job description" placeholder="Optional description copied from the listing" value={values.description} onChange={(e) => setValues({ ...values, description: e.target.value })} />
          <div className="flex flex-wrap items-center gap-3 sm:col-span-2">
            <Button type="submit" disabled={pending}>{pending ? "Adding…" : "Add job"}</Button>
            {message ? <p role="status" className="text-sm text-muted-foreground">{message}</p> : null}
          </div>
        </form>
      </details>
    </CardContent></Card>
  );
}
