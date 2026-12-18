"use client";

import { useCallback, useEffect, useState } from "react";

import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Checkbox } from "@/components/ui/checkbox";
import { Skeleton } from "@/components/ui/skeleton";
import { boardSearch, startBoardSearch, type BoardSearchOverview, type BoardSearchRun } from "@/lib/career-api";
import { sourceLabel } from "@/lib/job-search";
import {
  BOARD_SEARCH_PROVIDERS, checkOutcomeText, runActive, runScheduled, runSummary, scheduleText, softwareRolesText,
} from "@/lib/operations";

const when = (value: string | null) => (value ? new Date(value).toLocaleString() : "not yet");

/**
 * Admin: look for new employer boards in the Common Crawl index. Each run is capped, keeps only boards with listings in
 * India or open to India, and adds those with the most software roles for freshers first. A person still has to approve
 * them, unless the operator approved their system as a whole.
 */
export function BoardSearch({ onChanged }: { onChanged: () => void }) {
  const [overview, setOverview] = useState<BoardSearchOverview | null>(null);
  const [providers, setProviders] = useState<string[]>(["GREENHOUSE", "LEVER", "ASHBY"]);
  const [revalidate, setRevalidate] = useState(true);
  const [pending, setPending] = useState(false);
  const [message, setMessage] = useState("");

  const load = useCallback(async () => {
    try {
      setOverview(await boardSearch());
    } catch (problem) {
      setMessage(problem instanceof Error ? problem.message : "Board search is unavailable.");
    }
  }, []);
  useEffect(() => {
    const timer = setTimeout(() => void load(), 0);
    return () => clearTimeout(timer);
  }, [load]);

  // A run reads the index and boards in the background; refresh while one is waiting or running.
  const active = overview?.runs.some(runActive) ?? false;
  useEffect(() => {
    if (!active) return;
    const timer = setInterval(() => {
      void load();
      onChanged();
    }, 5000);
    return () => clearInterval(timer);
  }, [active, load, onChanged]);

  async function start() {
    setPending(true);
    setMessage("");
    try {
      await startBoardSearch(providers, revalidate);
      setMessage("Board search queued. Results appear here as it runs.");
    } catch (problem) {
      setMessage(problem instanceof Error ? problem.message : "The board search could not start.");
    }
    await load();
    setPending(false);
  }

  const toggle = (provider: string, on: boolean) =>
    setProviders((current) => (on ? [...current, provider] : current.filter((value) => value !== provider)));

  return (
    <Card>
      <CardHeader>
        <CardTitle>Find new employer boards</CardTitle>
        <CardDescription>
          Looks up job-board addresses in the public Common Crawl index, reads each board&apos;s public listings once, and
          adds boards with roles in India (or remote and open to India), starting with those that have the most software
          roles for freshers. Nothing is synced until a source&apos;s policy review is approved.
          {overview ? ` Each run reads up to ${overview.limits.indexRecords.toLocaleString("en-IN")} index records per address pattern, checks up to ${overview.limits.maxChecks} boards and adds up to ${overview.limits.maxAdded}; a checked board is skipped for ${overview.limits.recheckDays} days.` : ""}
          {overview ? ` ${scheduleText(overview.schedule, sourceLabel)}` : ""}
        </CardDescription>
      </CardHeader>
      <CardContent className="space-y-4 text-sm">
        <fieldset className="space-y-2">
          <legend className="font-medium">Systems to look for</legend>
          <div className="flex flex-wrap gap-x-5 gap-y-2">
            {BOARD_SEARCH_PROVIDERS.map((provider) => (
              <label key={provider} className="flex items-center gap-2">
                <Checkbox checked={providers.includes(provider)} onCheckedChange={(value) => toggle(provider, value === true)} />
                {sourceLabel(provider)}
              </label>
            ))}
          </div>
          <label className="flex items-center gap-2">
            <Checkbox checked={revalidate} onCheckedChange={(value) => setRevalidate(value === true)} />
            Also re-check sources whose board keeps failing, and disable those that are gone
          </label>
        </fieldset>
        <div className="flex flex-wrap items-center gap-3">
          <Button disabled={pending || active || providers.length === 0} onClick={() => void start()}>
            {active ? "Search running…" : pending ? "Starting…" : "Start board search"}
          </Button>
          {message ? <p role="status" className="text-muted-foreground">{message}</p> : null}
        </div>

        {!overview ? (
          <div className="space-y-2" aria-hidden="true"><Skeleton className="h-4 w-1/2" /><Skeleton className="h-16 w-full" /></div>
        ) : overview.runs.length === 0 ? (
          <p className="text-muted-foreground">No board searches yet.</p>
        ) : (
          <>
            <ul className="space-y-2" aria-label="Recent board searches">
              {overview.runs.slice(0, 5).map((run) => <RunRow key={run.id} run={run} />)}
            </ul>
            {overview.recent.length > 0 ? (
              <details>
                <summary className="cursor-pointer font-medium">Boards checked recently ({overview.recent.length})</summary>
                <div className="mt-2 overflow-x-auto">
                <table className="w-full">
                  <thead>
                    <tr className="text-left text-muted-foreground">
                      <th className="py-1 font-normal">System</th><th className="font-normal">Board</th>
                      <th className="font-normal">Result</th><th className="font-normal">Listings (India)</th>
                      <th className="font-normal">Software in India</th>
                    </tr>
                  </thead>
                  <tbody>
                    {overview.recent.map((check) => (
                      <tr key={`${check.provider}-${check.boardId}`} className="border-t align-top">
                        <td className="py-1">{sourceLabel(check.provider)}</td>
                        <td className="break-all">{check.boardId}</td>
                        <td>{checkOutcomeText(check.outcome)}{check.detail ? <span className="block text-xs text-muted-foreground">{check.detail}</span> : null}</td>
                        <td>{check.listings === null ? "–" : `${check.listings} (${check.indiaListings ?? 0})`}</td>
                        <td>{softwareRolesText(check)}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
                </div>
              </details>
            ) : null}
          </>
        )}
      </CardContent>
    </Card>
  );
}

function RunRow({ run }: { run: BoardSearchRun }) {
  return (
    <li className="space-y-1 rounded-lg border p-3">
      <div className="flex flex-wrap items-center gap-2">
        <Badge variant={run.status === "FAILED" ? "destructive" : run.status === "COMPLETED" ? "secondary" : "outline"}>
          {run.status.toLowerCase()}
        </Badge>
        <span>{run.providers.map(sourceLabel).join(", ")}{run.revalidate ? " · with re-checks" : ""}{runScheduled(run) ? " · started by the schedule" : ""}</span>
        <span className="text-muted-foreground">
          · {run.startedAt ? `started ${when(run.startedAt)}` : `queued ${when(run.createdAt)}`}
        </span>
      </div>
      <p className="text-muted-foreground">{runSummary(run)}</p>
      {run.notes ? <p className="text-xs text-muted-foreground">{run.notes}</p> : null}
      {run.error ? <p className="text-xs text-destructive">{run.error}</p> : null}
    </li>
  );
}
