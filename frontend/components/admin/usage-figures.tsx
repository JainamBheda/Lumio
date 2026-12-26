"use client";

import { useEffect, useState } from "react";

import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { adminMetrics, type AdminMetrics } from "@/lib/career-api";

/** Totals since the start: accounts, jobs and what AI has used. */
export function UsageFigures() {
  const [metrics, setMetrics] = useState<AdminMetrics | null>(null);
  const [error, setError] = useState("");
  useEffect(() => {
    let active = true;
    adminMetrics().then((loaded) => { if (active) setMetrics(loaded); })
      .catch((problem: unknown) => { if (active) setError(problem instanceof Error ? problem.message : "Totals are unavailable."); });
    return () => { active = false; };
  }, []);
  const figures: [string, string | number][] = metrics ? [
    ["Accounts", metrics.accounts], ["Applications", metrics.applications], ["Feedback", metrics.feedbackResponses],
    ["Verified contacts", metrics.verifiedContactRecords], ["AI calls", metrics.aiCalls],
    ["AI tokens in / out", `${metrics.aiInputTokens} / ${metrics.aiOutputTokens}`], ["Estimated AI cost", metrics.aiEstimatedCost],
  ] : [];
  return (
    <Card>
      <CardHeader><CardTitle>Totals</CardTitle></CardHeader>
      <CardContent>
        {metrics ? (
          <dl className="grid grid-cols-2 gap-4 text-sm sm:grid-cols-4">
            {figures.map(([label, value]) => <div key={label}><dt className="text-muted-foreground">{label}</dt><dd className="text-lg font-semibold tabular-nums">{value}</dd></div>)}
          </dl>
        ) : <p role={error ? "alert" : undefined} className="text-sm text-muted-foreground">{error || "Loading…"}</p>}
      </CardContent>
    </Card>
  );
}
