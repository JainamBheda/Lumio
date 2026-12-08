"use client";

import { useCallback, useEffect, useState } from "react";

import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Skeleton } from "@/components/ui/skeleton";
import { outreachOperations, type CodeCount, type OutreachOperations as Ops } from "@/lib/career-api";
import { percent, stepName } from "@/lib/contacts-api";
import { countText, headline, readable, sortedCounts, usdText } from "@/lib/operations";

const WINDOWS = [7, 30, 90] as const;
const DRAFT_LABELS: Record<string, string> = { NEEDS_USER: "Needs the candidate", FINDING_CONTACT: "Finding a contact" };
const GENERATOR_LABELS: Record<string, string> = { AI: "Written with AI", TEMPLATE: "From the style template" };

/** Admin: how the contact search, drafting, AI, credits and sending went. Counts and codes only. */
export function OutreachOperations() {
  const [days, setDays] = useState<number>(30);
  const [ops, setOps] = useState<Ops | null>(null);
  const [error, setError] = useState("");

  const load = useCallback(async (window: number) => {
    setOps(null);
    setError("");
    try {
      setOps(await outreachOperations(window));
    } catch (problem) {
      setError(problem instanceof Error ? problem.message : "Operations figures are unavailable.");
    }
  }, []);
  useEffect(() => {
    const timer = setTimeout(() => void load(days), 0);
    return () => clearTimeout(timer);
  }, [days, load]);

  return (
    <Card>
      <CardHeader>
        <div className="flex flex-wrap items-start justify-between gap-3">
          <div className="space-y-1.5">
            <CardTitle>Outreach operations</CardTitle>
            <CardDescription>
              Contact search, drafting, AI use, credits and sending. Counts and problem codes only: no addresses, names
              or email text.
            </CardDescription>
          </div>
          <div className="flex gap-1" role="group" aria-label="Time window">
            {WINDOWS.map((window) => (
              <Button key={window} size="sm" variant={window === days ? "secondary" : "ghost"} aria-pressed={window === days}
                onClick={() => setDays(window)}>
                {window} days
              </Button>
            ))}
          </div>
        </div>
      </CardHeader>
      <CardContent className="space-y-5 text-sm">
        {error ? (
          <div className="flex flex-wrap items-center gap-3">
            <p role="alert" className="text-destructive">{error}</p>
            <Button size="sm" variant="outline" onClick={() => void load(days)}>Retry</Button>
          </div>
        ) : !ops ? (
          <OperationsSkeleton />
        ) : (
          <>
            <dl className="grid gap-3 sm:grid-cols-2 lg:grid-cols-3">
              {headline(ops).map((tile) => (
                <div key={tile.label} className="rounded-lg border p-3">
                  <dt className="text-muted-foreground">{tile.label}</dt>
                  <dd className="text-xl font-semibold tabular-nums">{tile.value}</dd>
                  {tile.note ? <dd className="text-xs text-muted-foreground">{tile.note}</dd> : null}
                </div>
              ))}
            </dl>

            <section className="space-y-2" aria-labelledby="ops-steps">
              <h3 id="ops-steps" className="font-medium">Contact search steps</h3>
              {ops.contacts.runs === 0 ? <p className="text-muted-foreground">No searches in this window.</p> : (
                <table className="w-full">
                  <thead>
                    <tr className="text-left text-muted-foreground">
                      <th className="py-1 font-normal">Step</th><th className="font-normal">Ran</th><th className="font-normal">Found</th>
                      <th className="font-normal">Skipped</th><th className="font-normal">Failed or blocked</th><th className="font-normal">Hit rate</th>
                    </tr>
                  </thead>
                  <tbody>
                    {ops.contacts.steps.map((step) => (
                      <tr key={step.step} className="border-t">
                        <td className="py-1">{stepName(step.step)}</td><td>{step.ran}</td><td>{step.found}</td><td>{step.skipped}</td>
                        <td>{step.failed + step.blocked}</td><td>{step.ran === 0 ? "–" : percent(step.hitRate)}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              )}
            </section>

            <div className="grid gap-5 lg:grid-cols-2">
              <Counts title="Drafts by status" rows={sortedCounts(ops.drafting.drafts, DRAFT_LABELS)} empty="No drafts requested." />
              <Counts title="Ready drafts by how they were written" rows={sortedCounts(ops.drafting.readyBy, GENERATOR_LABELS)} empty="No drafts reached ready." />
              <Codes title="Why drafts stopped" rows={ops.drafting.draftProblems} empty="No draft problems." />
              <Counts title="Sends by status" rows={sortedCounts(ops.drafting.sends)} empty="Nothing sent or queued." />
              <Codes title="Send problems" rows={ops.drafting.sendErrors} empty="No send problems." />
              <Codes title="Paused send queues (now)" rows={ops.drafting.pausedQueues} empty="No queue is paused." />
            </div>

            <section className="grid gap-5 lg:grid-cols-2">
              <div className="space-y-1">
                <h3 className="font-medium">AI for styled emails</h3>
                <p className="text-muted-foreground">
                  {countText(ops.ai.calls)} calls · {countText(ops.ai.completed)} completed · {countText(ops.ai.failed)} failed ·{" "}
                  {countText(ops.ai.rejected)} refused before sending
                </p>
                <p className="text-muted-foreground">
                  {countText(ops.ai.inputTokens)} input tokens ({countText(ops.ai.cachedInputTokens)} cached) ·{" "}
                  {countText(ops.ai.outputTokens)} output · estimated {usdText(ops.ai.estimatedCost)}
                </p>
              </div>
              <div className="space-y-1">
                <h3 className="font-medium">Credits</h3>
                <p className="text-muted-foreground">
                  {countText(ops.credits.spent)} spent on {countText(ops.credits.spends)} drafts · {countText(ops.credits.refunded)} refunded ·{" "}
                  {countText(ops.credits.heldNow)} held for drafts in progress
                </p>
                <p className="text-muted-foreground">
                  {countText(ops.credits.granted)} granted · {countText(ops.credits.toppedUp)} topped up · {countText(ops.credits.adjusted)} adjusted
                </p>
              </div>
            </section>
          </>
        )}
      </CardContent>
    </Card>
  );
}

function Counts({ title, rows, empty }: { title: string; rows: [string, number][]; empty: string }) {
  return (
    <section className="space-y-1">
      <h3 className="font-medium">{title}</h3>
      {rows.length === 0 ? <p className="text-muted-foreground">{empty}</p> : (
        <ul className="space-y-0.5">
          {rows.map(([label, count]) => (
            <li key={label} className="flex justify-between gap-3 border-b border-dashed py-0.5 last:border-0">
              <span>{label}</span><span className="tabular-nums">{countText(count)}</span>
            </li>
          ))}
        </ul>
      )}
    </section>
  );
}

function Codes({ title, rows, empty }: { title: string; rows: CodeCount[]; empty: string }) {
  return <Counts title={title} rows={rows.map((row) => [readable(row.code), row.count])} empty={empty} />;
}

function OperationsSkeleton() {
  return (
    <div className="space-y-4" aria-hidden="true">
      <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-3">
        {Array.from({ length: 6 }, (_, index) => <Skeleton key={index} className="h-20 w-full" />)}
      </div>
      <Skeleton className="h-32 w-full" />
      <div className="grid gap-5 lg:grid-cols-2"><Skeleton className="h-24 w-full" /><Skeleton className="h-24 w-full" /></div>
    </div>
  );
}
