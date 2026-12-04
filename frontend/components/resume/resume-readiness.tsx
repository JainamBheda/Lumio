"use client";

import { useCallback, useEffect, useState } from "react";

import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { dismissRecommendation, getReadiness, restoreRecommendations, savedJobs, type Job, type Readiness } from "@/lib/career-api";

export function ResumeReadiness() {
  const [data, setData] = useState<Readiness | null>(null);
  const [jobs, setJobs] = useState<Job[]>([]);
  const [jobId, setJobId] = useState("");
  const [error, setError] = useState("");

  const load = useCallback(async () => {
    try {
      setData(await getReadiness(jobId || undefined));
      setError("");
    } catch (problem) {
      setError(problem instanceof Error ? problem.message : "The readiness check is unavailable.");
    }
  }, [jobId]);
  useEffect(() => {
    const timer = setTimeout(() => void load(), 0);
    return () => clearTimeout(timer);
  }, [load]);
  useEffect(() => {
    savedJobs().then(setJobs).catch(() => setJobs([]));
  }, []);

  async function act(action: () => Promise<void>) {
    try {
      await action();
      await load();
    } catch (problem) {
      setError(problem instanceof Error ? problem.message : "That change could not be saved.");
    }
  }

  const report = data?.report;
  return (
    <Card>
      <CardHeader>
        <CardTitle>Resume readiness</CardTitle>
        <CardDescription>{data?.disclaimer ?? "Checks your confirmed resume details for completeness and clarity."}</CardDescription>
      </CardHeader>
      <CardContent className="space-y-4">
        {error ? <p role="alert" className="text-sm text-destructive">{error}</p> : null}
        {data && !data.confirmed ? <p className="text-sm text-muted-foreground">Upload your resume and confirm the extracted details to see this check.</p> : null}
        {report ? (
          <>
            <div className="flex flex-wrap items-end justify-between gap-3">
              <p className="text-3xl font-semibold">{report.total ?? "–"}<span className="text-base font-normal text-muted-foreground"> / 100</span></p>
              <label className="grid gap-1 text-xs text-muted-foreground">
                Compare with a saved job
                <select className="h-9 rounded-lg border border-input bg-background px-3 text-sm text-foreground" value={jobId} onChange={(e) => setJobId(e.target.value)}>
                  <option value="">No target job</option>
                  {jobs.map((job) => <option key={job.id} value={job.id}>{job.title} · {job.company}</option>)}
                </select>
              </label>
            </div>
            <ul className="divide-y">
              {report.dimensions.map((dimension) => (
                <li key={dimension.key} className="space-y-1 py-3 text-sm">
                  <div className="flex justify-between gap-3">
                    <p className="font-medium">{dimension.name}</p>
                    <p className="text-muted-foreground">{dimension.percent === null ? "Not scored" : `${dimension.percent}%`} · weight {dimension.weight}</p>
                  </div>
                  {dimension.positives.map((text) => <p key={text} className="text-muted-foreground">✓ {text}</p>)}
                  {dimension.deductions.map((item) => (
                    <div key={item.key} className="flex items-start justify-between gap-3 rounded-lg bg-muted/50 p-2">
                      <div>
                        <p>{item.message}</p>
                        {item.evidence ? <p className="text-xs text-muted-foreground">From your resume or the job: “{item.evidence}”</p> : null}
                      </div>
                      <Button size="sm" variant="ghost" onClick={() => void act(() => dismissRecommendation(item.key))}>Dismiss</Button>
                    </div>
                  ))}
                </li>
              ))}
            </ul>
            <p className="text-xs text-muted-foreground">
              Rubric {report.version}. If a detail was read wrongly, correct it under Review extracted details.
              {data.dismissed ? " Dismissed suggestions are hidden but still count." : ""}
            </p>
            {data.dismissed ? <Button size="sm" variant="outline" onClick={() => void act(restoreRecommendations)}>Show {data.dismissed} dismissed</Button> : null}
          </>
        ) : null}
      </CardContent>
    </Card>
  );
}
