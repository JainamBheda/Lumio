"use client";

import { useCredits } from "@/components/app/credit-balance";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { activityAmount, creditCount, creditStatus, planName } from "@/lib/credits-api";

const dateFormat = new Intl.DateTimeFormat("en-IN", { dateStyle: "medium", timeStyle: "short" });

/** The plan and credit history on the Settings page. Paid plans are a placeholder until pricing is decided. */
export function PlanCard() {
  const { summary, status, error } = useCredits();
  return (
    <Card id="plan" className="scroll-mt-20">
      <CardHeader>
        <CardTitle>Plan and credits</CardTitle>
        <CardDescription>
          One credit is used when an outreach email is ready for you to review. If Lumio can’t finish a draft, the
          credit goes back to you.
        </CardDescription>
      </CardHeader>
      <CardContent className="space-y-5">
        {status === "error" ? <p role="alert" className="text-sm text-destructive">{error}</p> : null}
        {summary ? (
          <>
            <dl className="grid gap-3 sm:grid-cols-3">
              <div className="rounded-lg border p-3">
                <dt className="text-xs text-muted-foreground">Plan</dt>
                <dd className="mt-1 font-medium">{planName(summary.plan)}</dd>
              </div>
              <div className="rounded-lg border p-3">
                <dt className="text-xs text-muted-foreground">Available</dt>
                <dd className="mt-1 font-medium">{creditStatus(summary).label}</dd>
              </div>
              <div className="rounded-lg border p-3">
                <dt className="text-xs text-muted-foreground">Set aside for drafts in progress</dt>
                <dd className="mt-1 font-medium">{creditCount(summary.held)}</dd>
              </div>
            </dl>
            <div className="rounded-lg border border-dashed p-4">
              <p className="text-sm font-medium">Need more credits?</p>
              <p className="mt-1 text-sm text-muted-foreground">
                Paid plans and top-ups aren’t available yet. Your free credits stay in your account until you use them.
              </p>
            </div>
            {summary.recent.length > 0 ? (
              <div className="space-y-2">
                <p className="text-sm font-medium">Recent changes</p>
                <ul className="divide-y rounded-lg border text-sm">
                  {summary.recent.map((item, index) => (
                    <li key={`${item.at}-${index}`} className="flex items-center justify-between gap-3 px-3 py-2">
                      <div className="min-w-0">
                        <p className="truncate">{item.reason}</p>
                        <p className="text-xs text-muted-foreground">{dateFormat.format(new Date(item.at))}</p>
                      </div>
                      <span className={item.delta > 0 ? "font-medium text-emerald-700 dark:text-emerald-400" : "font-medium"}>
                        {activityAmount(item)}
                      </span>
                    </li>
                  ))}
                </ul>
              </div>
            ) : null}
          </>
        ) : status !== "error" ? (
          <div className="h-24 animate-pulse rounded-lg bg-muted/60" aria-hidden="true" />
        ) : null}
      </CardContent>
    </Card>
  );
}
