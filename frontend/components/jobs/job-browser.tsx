"use client";

import Link from "next/link";
import { useCallback, useEffect, useState, type FormEvent } from "react";
import { BookmarkIcon } from "lucide-react";

import { ErrorState } from "@/components/common/error-state";
import { LoadingPanel } from "@/components/common/loading-panel";
import { PageHeader } from "@/components/common/page-header";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { importJob, saveJob, searchJobs, unsaveJob, type Job, type JobFilters, type JobPage } from "@/lib/career-api";
import { activeFilterCount, attribution, freshness, pageCount, sourceOptions } from "@/lib/job-search";
import { eligibilityLabel, scoreLabel } from "@/lib/match-labels";

const PAGE_SIZE = 20;
const initialFilters: JobFilters = { query: "", location: "", employmentType: "", workMode: "", source: "", postedWithinDays: "", experienceMax: "", graduationYear: "", eligibility: "" };
const selectClass = "h-9 w-full rounded-lg border border-input bg-card px-3 text-sm";

function Select({ label, value, options, onChange }: { label: string; value: string; options: [string, string][]; onChange: (value: string) => void }) {
  return (
    <label className="grid gap-1 text-xs text-muted-foreground">
      {label}
      <select className={`${selectClass} text-foreground`} value={value} onChange={(event) => onChange(event.target.value)}>
        {options.map(([option, text]) => <option key={option} value={option}>{text}</option>)}
      </select>
    </label>
  );
}

export function JobBrowser() {
  const [filters, setFilters] = useState<JobFilters>(initialFilters);
  const [sort, setSort] = useState("BEST_MATCH");
  const [page, setPage] = useState(0);
  const [result, setResult] = useState<JobPage | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");
  const [pending, setPending] = useState("");

  const load = useCallback(async () => {
    setLoading(true);
    setError("");
    try {
      setResult(await searchJobs({ ...filters, sort, page, size: PAGE_SIZE }));
    } catch (problem) {
      setError(problem instanceof Error ? problem.message : "Couldn't load jobs.");
    } finally {
      setLoading(false);
    }
  }, [filters, sort, page]);
  // A short delay so that typing does not send a request for every key.
  useEffect(() => {
    const timer = setTimeout(() => void load(), 300);
    return () => clearTimeout(timer);
  }, [load]);

  function change(key: keyof JobFilters, value: string) {
    setFilters((current) => ({ ...current, [key]: value }));
    setPage(0);
  }

  async function toggle(job: Job) {
    setPending(job.id);
    try {
      await (job.saved ? unsaveJob(job.id) : saveJob(job.id));
      setResult((current) => current && { ...current, items: current.items.map((item) => item.id === job.id ? { ...item, saved: !item.saved } : item) });
    } catch (problem) {
      setError(problem instanceof Error ? problem.message : "Couldn't update saved job.");
    } finally {
      setPending("");
    }
  }

  const filtered = activeFilterCount(filters);
  const pages = result ? pageCount(result.total, result.size) : 1;

  return (
    <div className="space-y-5">
      <PageHeader eyebrow="Apply Jobs" title="Search all jobs" description="Every listing, including those outside your match range. Each keeps its source and when it was last checked. You apply on the employer's own page." actions={<><Button asChild variant="outline"><Link href="/jobs">Your matches</Link></Button><Button asChild variant="outline"><Link href="/jobs?tab=saved">Saved jobs</Link></Button></>} />

      <section aria-label="Search and filters" className="space-y-3">
        <div className="grid gap-3 sm:grid-cols-2">
          <Input aria-label="Search roles, skills or companies" placeholder="Role, skill or company" value={filters.query} onChange={(event) => change("query", event.target.value)} />
          <Input aria-label="Location" placeholder="City or location" value={filters.location} onChange={(event) => change("location", event.target.value)} />
        </div>
        <div className="grid grid-cols-2 gap-3 md:grid-cols-4">
          <Select label="Eligibility" value={filters.eligibility ?? ""} onChange={(v) => change("eligibility", v)} options={[["", "Any"], ["ELIGIBLE", "Eligible"], ["POTENTIALLY_ELIGIBLE", "Potentially eligible"], ["NOT_ELIGIBLE", "Not eligible"], ["INSUFFICIENT_DATA", "Not enough information"]]} />
          <Select label="Employment type" value={filters.employmentType ?? ""} onChange={(v) => change("employmentType", v)} options={[["", "Any"], ["FULL_TIME", "Full time"], ["INTERNSHIP", "Internship"], ["PART_TIME", "Part time"], ["CONTRACT", "Contract"], ["UNKNOWN", "Not stated"]]} />
          <Select label="Work mode" value={filters.workMode ?? ""} onChange={(v) => change("workMode", v)} options={[["", "Any"], ["ONSITE", "On-site"], ["HYBRID", "Hybrid"], ["REMOTE", "Remote"], ["UNKNOWN", "Not stated"]]} />
          <Select label="Experience asked" value={filters.experienceMax ?? ""} onChange={(v) => change("experienceMax", v)} options={[["", "Any"], ["0", "None or not stated"], ["1", "Up to 1 year"], ["3", "Up to 3 years"], ["5", "Up to 5 years"]]} />
          <Select label="Your batch" value={filters.graduationYear ?? ""} onChange={(v) => change("graduationYear", v)} options={[["", "Any"], ["2025", "2025"], ["2026", "2026"], ["2027", "2027"], ["2028", "2028"]]} />
          <Select label="Posted" value={filters.postedWithinDays ?? ""} onChange={(v) => change("postedWithinDays", v)} options={[["", "Any time"], ["1", "Past day"], ["7", "Past week"], ["30", "Past month"]]} />
          <Select label="Source" value={filters.source ?? ""} onChange={(v) => change("source", v)} options={[["", "Any"], ...sourceOptions]} />
          <Select label="Sort by" value={sort} onChange={(v) => { setSort(v); setPage(0); }} options={[["BEST_MATCH", "Best match"], ["NEWEST", "Newest"], ["VERIFIED", "Recently checked"], ["TITLE", "Title"]]} />
        </div>
        <div className="flex flex-wrap items-center justify-between gap-2 text-sm text-muted-foreground">
          <p role="status">{result && !loading ? `${result.total} ${result.total === 1 ? "job" : "jobs"}` : "Searching…"}{result?.truncated ? " (match order covers the newest 3,000)" : ""}</p>
          {filtered ? <Button size="sm" variant="ghost" onClick={() => { setFilters(initialFilters); setPage(0); }}>Clear {filtered} {filtered === 1 ? "filter" : "filters"}</Button> : null}
        </div>
      </section>

      {error ? <ErrorState title="Jobs could not be loaded" description={error} retry={<Button variant="outline" onClick={() => void load()}>Try again</Button>} /> : null}
      {loading ? <LoadingPanel /> : result && result.items.length === 0 ? (
        <Card><CardHeader>
          <CardTitle>{filtered ? "No jobs match these filters" : "No jobs yet"}</CardTitle>
          <CardDescription>{filtered ? "Remove a filter or search for something broader." : "We have no listings to show yet. You can add a job link you found elsewhere below."}</CardDescription>
        </CardHeader></Card>
      ) : (
        <ul className="divide-y rounded-xl border bg-card">
          {result?.items.map((job) => {
            const state = freshness(job);
            return (
              <li key={job.id} className="flex gap-3 p-4 transition-colors hover:bg-muted/40">
                <div className="min-w-0 flex-1 space-y-1">
                  <h2 className="font-medium"><Link className="decoration-pumpkin decoration-2 underline-offset-4 hover:underline" href={`/jobs/${job.id}`}>{job.title}</Link></h2>
                  <p className="text-sm text-muted-foreground">{[job.company, job.location, job.employmentType === "UNKNOWN" ? "" : job.employmentType.replaceAll("_", " ").toLowerCase()].filter(Boolean).join(" · ")}</p>
                  <p className="text-sm"><span className="font-medium">{eligibilityLabel(job.eligibility)}</span> · {scoreLabel(job.compatibilityScore)}</p>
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

      <ImportJob onAdded={() => void load()} />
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
