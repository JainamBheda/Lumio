"use client";

import { useCallback, useEffect, useState } from "react";

import { AddEmployer } from "@/components/admin/add-employer";
import { ContactFinder } from "@/components/admin/contact-finder";
import { DuplicateReview } from "@/components/admin/duplicate-review";
import { JobSources } from "@/components/admin/job-sources";
import { Moderation, ProductUse } from "@/components/admin/moderation";
import { OutreachOperations } from "@/components/admin/outreach-operations";
import { RecordContact } from "@/components/admin/record-contact";
import { SupplyDashboard } from "@/components/admin/supply-dashboard";
import { UsageFigures } from "@/components/admin/usage-figures";
import { ErrorState } from "@/components/common/error-state";
import { PageHeader } from "@/components/common/page-header";
import { openSection, SectionTabs } from "@/components/common/section-tabs";
import { Button } from "@/components/ui/button";
import {
  adminSources, contactReports, jobReports, listingsNeedingReview, type ReviewListing, type SourceHealth,
} from "@/lib/career-api";
import { groupCounts, type SourceGroup } from "@/lib/job-sources";

export default function AdminPage() {
  const [sources, setSources] = useState<SourceHealth[] | null>(null);
  const [duplicates, setDuplicates] = useState<ReviewListing[] | null>(null);
  const [reports, setReports] = useState<number | null>(null);
  const [error, setError] = useState("");
  // Null until chosen: the list opens on what needs approval, or on everything when nothing does.
  const [chosen, setChosen] = useState<SourceGroup | "ALL" | null>(null);

  const loadReview = useCallback(async () => {
    try {
      const [waiting, jobs, contacts] = await Promise.all([listingsNeedingReview(), jobReports(), contactReports()]);
      setDuplicates(waiting);
      setReports(jobs.length + contacts.length);
    } catch (problem) {
      setError(problem instanceof Error ? problem.message : "What needs review couldn't be loaded.");
    }
  }, []);
  const loadSources = useCallback(async () => {
    try {
      setSources(await adminSources());
      setError("");
    } catch (problem) {
      setError(problem instanceof Error ? problem.message : "Employers couldn't be loaded.");
    }
  }, []);
  const load = useCallback(() => { void loadSources(); void loadReview(); }, [loadSources, loadReview]);
  useEffect(() => {
    const timer = setTimeout(load, 0);
    return () => clearTimeout(timer);
  }, [load]);

  const counts = groupCounts(sources ?? []);
  const group = chosen ?? (counts.APPROVAL > 0 ? "APPROVAL" : "ALL");
  const toReview = (duplicates?.length ?? 0) + (reports ?? 0);
  const show = (next: SourceGroup) => { setChosen(next); openSection("jobs"); };
  const todo = [
    { count: counts.APPROVAL, one: "employer waits for your approval", text: "employers wait for your approval", action: "Approve", go: () => show("APPROVAL") },
    { count: counts.PROBLEM, one: "employer has a problem with its jobs", text: "employers have a problem with their jobs", action: "See why", go: () => show("PROBLEM") },
    { count: duplicates?.length ?? 0, one: "listing may be a duplicate", text: "listings may be duplicates", action: "Check", go: () => openSection("review") },
    { count: reports ?? 0, one: "report from a candidate", text: "reports from candidates", action: "Read", go: () => openSection("review") },
  ].filter((item) => item.count > 0);
  const loaded = sources !== null && duplicates !== null;

  return (
    <div className="space-y-6">
      <PageHeader title="Admin" />
      {error ? <ErrorState title="Something couldn't be loaded" description={error} retry={<Button variant="outline" onClick={load}>Retry</Button>} /> : null}
      <SectionTabs label="Admin sections" sections={[
        {
          id: "overview", label: "Overview", content: (
            <>
              <section aria-labelledby="todo-title" className="space-y-3">
                <h2 id="todo-title" className="text-lg font-semibold">To do</h2>
                {todo.length > 0 ? (
                  <ul className="divide-y rounded-xl border bg-card">
                    {todo.map((item) => (
                      <li key={item.text} className="flex items-center gap-3 p-3 text-sm">
                        <span className="min-w-10 text-right text-lg font-semibold tabular-nums">{item.count}</span>
                        <span className="min-w-0 flex-1">{item.count === 1 ? item.one : item.text}</span>
                        <Button size="sm" variant="outline" onClick={item.go}>{item.action}</Button>
                      </li>
                    ))}
                  </ul>
                ) : <p className="text-sm text-muted-foreground">{loaded ? "Nothing needs you right now." : error ? "Not loaded." : "Loading…"}</p>}
              </section>
              <SupplyDashboard />
            </>
          ),
        },
        {
          id: "jobs", label: "Get jobs", count: counts.APPROVAL, content: (
            <>
              <AddEmployer onAdded={() => void loadSources()} />
              <JobSources sources={sources} reload={loadSources} group={group} onGroup={setChosen} />
            </>
          ),
        },
        {
          id: "review", label: "Review", count: toReview, content: (
            <>
              <DuplicateReview listings={duplicates} onApproved={(id) => setDuplicates((current) => current?.filter((item) => item.id !== id) ?? null)} />
              <Moderation onChanged={() => void loadReview()} />
            </>
          ),
        },
        { id: "contacts", label: "Contacts", content: <><ContactFinder /><RecordContact /></> },
        { id: "usage", label: "Usage", content: <><UsageFigures /><ProductUse /><OutreachOperations /></> },
      ]} />
    </div>
  );
}
