"use client";

import Link from "next/link";
import { useEffect, useState } from "react";
import { ArrowRightIcon } from "lucide-react";

import { ErrorState } from "@/components/common/error-state";
import { PageHeader } from "@/components/common/page-header";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Skeleton } from "@/components/ui/skeleton";
import { getReadiness, myMetrics } from "@/lib/career-api";
import { applicationCount, bestMatches, DASHBOARD_MATCHES, nextStep } from "@/lib/dashboard";
import { freshness } from "@/lib/job-search";
import { eligibilityLabel, scoreLabel } from "@/lib/match-labels";

type Loaded<T> = { data: T | null; error: string };

const pending = (section: Loaded<unknown>) => section.data === null && !section.error;

/** Loads one part of the dashboard on its own, so each section appears as soon as its data does. */
function useSection<T>(load: () => Promise<T>, unavailable: string): Loaded<T> {
  const [state, setState] = useState<Loaded<T>>({ data: null, error: "" });
  useEffect(() => {
    let active = true;
    load()
      .then((data) => { if (active) setState({ data, error: "" }); })
      .catch((problem: unknown) => { if (active) setState({ data: null, error: problem instanceof Error ? problem.message : unavailable }); });
    return () => { active = false; };
  }, [load, unavailable]);
  return state;
}

export default function DashboardPage() {
  const matches = useSection(bestMatches, "Your matches are unavailable.");
  const readiness = useSection(getReadiness, "Your resume check is unavailable.");
  const metrics = useSection(myMetrics, "Your summary is unavailable.");

  const applications = metrics.data ? applicationCount(metrics.data) : null;
  const step = readiness.data && applications !== null ? nextStep(readiness.data, applications) : null;
  const failed = [readiness, metrics].find((section) => section.error);
  const stats: { label: string; href: string; section: Loaded<unknown>; value: number | string | undefined }[] = [
    { label: "Applications", href: "/applications", section: metrics, value: applications ?? undefined },
    { label: "Saved jobs", href: "/jobs?tab=saved", section: metrics, value: metrics.data?.savedJobs },
    { label: "Open reminders", href: "/applications", section: metrics, value: metrics.data?.remindersOpen },
    { label: "Resume readiness", href: "/resume", section: readiness, value: readiness.data?.report?.total ?? "Not checked" },
  ];

  return (
    <div className="space-y-6">
      <PageHeader eyebrow="Your workspace" title="Dashboard" description="What to do next, and the roles that fit you best." />
      {failed ? <ErrorState title="Summary unavailable" description={failed.error} /> : null}

      {step ? (
        <Card className="dark ember-soft bg-background ring-0">
          <CardHeader><CardTitle className="text-lg font-semibold">{step.title}</CardTitle><CardDescription>{step.text}</CardDescription></CardHeader>
          <CardContent><Button asChild><Link href={step.href}>{step.label}<ArrowRightIcon aria-hidden="true" /></Link></Button></CardContent>
        </Card>
      ) : failed ? null : (
        <Card aria-busy="true">
          <CardHeader className="space-y-2"><Skeleton className="h-5 w-48" /><Skeleton className="h-4 w-full max-w-md" /></CardHeader>
          <CardContent><Skeleton className="h-8 w-32" /></CardContent>
        </Card>
      )}

      <section aria-labelledby="best-heading" aria-busy={!matches.data && !matches.error} className="space-y-3">
        <div className="flex items-center justify-between gap-3">
          <h2 id="best-heading" className="font-semibold">Best matches</h2>
          {matches.data ? (
            <Button asChild variant="link" className="px-0"><Link href="/jobs">All {matches.data.counts.matches} matches</Link></Button>
          ) : null}
        </div>
        {matches.error ? (
          <p className="text-sm text-destructive">{matches.error}</p>
        ) : !matches.data ? (
          <ul className="divide-y rounded-xl border bg-card" aria-hidden="true">
            {Array.from({ length: DASHBOARD_MATCHES }, (_, index) => (
              <li key={index} className="space-y-2 p-4">
                <Skeleton className="h-4 w-2/3 max-w-sm" />
                <Skeleton className="h-3 w-1/2 max-w-xs" />
              </li>
            ))}
          </ul>
        ) : matches.data.items.length === 0 && matches.data.status.aboveLevel > 0 ? (
          <p className="text-sm text-muted-foreground">
            No fresher-friendly matches yet. Roles that ask for more experience are in <Link className="underline" href="/jobs">Apply Jobs</Link>.
          </p>
        ) : matches.data.items.length === 0 ? (
          <p className="text-sm text-muted-foreground">
            No matches yet. Add your target roles and skills on the <Link className="underline" href="/resume">Resume</Link> page.
          </p>
        ) : (
          <ul className="divide-y rounded-xl border bg-card">
            {matches.data.items.map((job) => (
              <li key={job.id} className="group relative space-y-1 p-4 pr-12 transition-colors first:rounded-t-xl last:rounded-b-xl hover:bg-muted/50">
                <Link className="font-medium decoration-pumpkin decoration-2 underline-offset-4 after:absolute after:inset-0 group-hover:underline" href={`/jobs/${job.id}`}>{job.title}</Link>
                <ArrowRightIcon aria-hidden="true" className="absolute top-1/2 right-4 size-4 -translate-y-1/2 text-muted-foreground transition group-hover:text-foreground motion-safe:group-hover:translate-x-1" />
                <p className="text-sm text-muted-foreground">{job.company}{job.location ? ` · ${job.location}` : ""}</p>
                <p className="text-sm">{eligibilityLabel(job.eligibility)} · {scoreLabel(job.score)}</p>
                <p className="text-xs text-muted-foreground">{freshness(job).label}</p>
              </li>
            ))}
          </ul>
        )}
      </section>

      <dl className="grid grid-cols-2 gap-4 sm:grid-cols-4" aria-busy={pending(metrics) || pending(readiness)}>
        {stats.map(({ label, href, section, value }) => (
          <div key={label} className="lift relative rounded-xl border bg-card p-4">
            <dt className="text-xs text-muted-foreground"><Link className="after:absolute after:inset-0 after:rounded-xl" href={href}>{label}</Link></dt>
            <dd className="mt-1 text-2xl font-semibold">
              {pending(section) ? <Skeleton className="h-8 w-12" /> : section.error ? "—" : value}
            </dd>
          </div>
        ))}
      </dl>
    </div>
  );
}
