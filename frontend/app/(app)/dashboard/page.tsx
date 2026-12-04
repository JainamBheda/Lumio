"use client";

import Link from "next/link";
import { useEffect, useState } from "react";

import { ErrorState } from "@/components/common/error-state";
import { LoadingPanel } from "@/components/common/loading-panel";
import { PageHeader } from "@/components/common/page-header";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { applications, getReadiness, myMetrics, searchJobs, type Application, type JobPage, type Readiness, type UserMetrics } from "@/lib/career-api";
import { freshness } from "@/lib/job-search";
import { eligibilityLabel, scoreLabel } from "@/lib/match-labels";

type Summary = { best: JobPage; apps: Application[]; readiness: Readiness; metrics: UserMetrics };

/** The single most useful thing to do next. */
function nextStep({ readiness, apps }: Summary) {
  if (!readiness.confirmed) {
    return { title: "Add your resume", text: "Confirm your resume details so jobs can be compared with your real skills.", href: "/resume", label: "Go to resume" };
  }
  if (apps.length === 0) {
    return { title: "Track your first application", text: "Open a role that fits and choose Track application.", href: "/jobs", label: "Browse jobs" };
  }
  return { title: "Keep your tracker current", text: "Update stages and set follow-up reminders.", href: "/applications", label: "Open applications" };
}

export default function DashboardPage() {
  const [summary, setSummary] = useState<Summary | null>(null);
  const [error, setError] = useState("");

  useEffect(() => {
    const timer = setTimeout(() => {
      Promise.all([searchJobs({ sort: "BEST_MATCH", size: 5 }), applications(), getReadiness(), myMetrics()])
        .then(([best, apps, readiness, metrics]) => setSummary({ best, apps, readiness, metrics }))
        .catch((problem) => setError(problem instanceof Error ? problem.message : "Your summary is unavailable."));
    }, 0);
    return () => clearTimeout(timer);
  }, []);

  const step = summary ? nextStep(summary) : null;
  return (
    <div className="space-y-6">
      <PageHeader eyebrow="Your workspace" title="Dashboard" description="What to do next, and the roles that fit you best." />
      {error ? <ErrorState title="Summary unavailable" description={error} /> : null}
      {!summary || !step ? (error ? null : <LoadingPanel />) : (
        <>
          <Card>
            <CardHeader><CardTitle>{step.title}</CardTitle><CardDescription>{step.text}</CardDescription></CardHeader>
            <CardContent><Button asChild><Link href={step.href}>{step.label}</Link></Button></CardContent>
          </Card>

          <section aria-labelledby="best-heading" className="space-y-3">
            <div className="flex items-center justify-between gap-3">
              <h2 id="best-heading" className="font-semibold">Best matches</h2>
              <Button asChild variant="link" className="px-0"><Link href="/jobs">All {summary.best.total} jobs</Link></Button>
            </div>
            {summary.best.items.length === 0 ? (
              <p className="text-sm text-muted-foreground">No jobs yet.</p>
            ) : (
              <ul className="divide-y rounded-xl border bg-card">
                {summary.best.items.map((job) => (
                  <li key={job.id} className="space-y-1 p-4">
                    <Link className="font-medium hover:underline" href={`/jobs/${job.id}`}>{job.title}</Link>
                    <p className="text-sm text-muted-foreground">{job.company}{job.location ? ` · ${job.location}` : ""}</p>
                    <p className="text-sm">{eligibilityLabel(job.eligibility)} · {scoreLabel(job.compatibilityScore)}</p>
                    <p className="text-xs text-muted-foreground">{freshness(job).label}</p>
                  </li>
                ))}
              </ul>
            )}
          </section>

          <dl className="grid gap-4 sm:grid-cols-4">
            {[
              ["Applications", summary.apps.length],
              ["Saved jobs", summary.metrics.savedJobs],
              ["Open reminders", summary.metrics.remindersOpen],
              ["Resume readiness", summary.readiness.report?.total ?? "Not checked"],
            ].map(([label, value]) => (
              <div key={String(label)} className="rounded-xl border bg-card p-4">
                <dt className="text-xs text-muted-foreground">{label}</dt>
                <dd className="mt-1 text-2xl font-semibold">{value}</dd>
              </div>
            ))}
          </dl>
        </>
      )}
    </div>
  );
}
