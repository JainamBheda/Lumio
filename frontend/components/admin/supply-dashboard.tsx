"use client";

import { useCallback, useEffect, useState, type CSSProperties } from "react";

import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { jobSupplyOverview, type SupplyDay, type SupplyOverview } from "@/lib/career-api";
import { sourceLabel } from "@/lib/job-search";
import { dayLabel, dayTotals, healthSummary, niceMax, percent, type HealthTone } from "@/lib/job-supply";

/*
 * Chart colours, checked with the dataviz palette validator against the card surface in each mode.
 * Added/closed is a categorical pair (brand amber, info blue). Sync results use a quiet neutral for
 * successes so only failures stand out; every value is also in the legend totals and the table view.
 */
const chartColours = `
.supply-viz { --viz-added: #a65c12; --viz-closed: #017e9a; --viz-ok: #c2bdb5; --viz-failed: #d42325; --viz-grid: oklch(0.91 0.018 85); }
.dark .supply-viz { --viz-added: #cc8730; --viz-closed: #1f93b8; --viz-ok: #514c46; --viz-failed: #e9504d; --viz-grid: oklch(1 0 0 / 12%); }
`;

const toneDot: Record<HealthTone, string> = {
  critical: "bg-destructive",
  warning: "bg-warning",
  good: "bg-success",
  neutral: "bg-muted-foreground/40",
};

const number = (value: number) => value.toLocaleString("en-IN");
const when = (value: string) => new Date(value).toLocaleString();

export function SupplyDashboard() {
  const [data, setData] = useState<SupplyOverview | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");
  const [asTable, setAsTable] = useState(false);

  const load = useCallback(async () => {
    setLoading(true);
    try {
      setData(await jobSupplyOverview());
      setError("");
    } catch (e) {
      setError(e instanceof Error ? e.message : "The job supply overview is unavailable.");
    } finally {
      setLoading(false);
    }
  }, []);
  useEffect(() => {
    const timer = setTimeout(() => void load(), 0);
    return () => clearTimeout(timer);
  }, [load]);

  if (!data) {
    return (
      <Card>
        <CardHeader>
          <CardTitle>Job supply</CardTitle>
          <CardDescription>{error || "Loading the overview…"}</CardDescription>
        </CardHeader>
        {error ? <CardContent><Button variant="outline" onClick={() => void load()}>Retry</Button></CardContent> : null}
      </Card>
    );
  }

  const { listings, freshness } = data;
  const health = healthSummary(data.sourceHealth);
  const totals = dayTotals(data.days);
  const freshTotal = freshness.checkedLastDay + freshness.checkedLastWeek + freshness.unconfirmed;
  const providerMax = niceMax(Math.max(0, ...data.providers.map((row) => row.visibleListings)));

  return (
    <section aria-labelledby="supply-title" className={`supply-viz space-y-4 transition-opacity ${loading ? "opacity-60" : ""}`}>
      <style>{chartColours}</style>
      <div className="flex flex-wrap items-end justify-between gap-3">
        <div>
          <h2 id="supply-title" className="text-lg font-semibold">Job supply</h2>
          <p className="text-sm text-muted-foreground">
            Public listings candidates can find, how fresh they are and how syncs went. Updated {when(data.generatedAt)}.
          </p>
        </div>
        <div className="flex gap-2">
          <Button variant="outline" size="sm" aria-pressed={asTable} onClick={() => setAsTable((value) => !value)}>
            {asTable ? "Show charts" : "Show as tables"}
          </Button>
          <Button variant="outline" size="sm" disabled={loading} onClick={() => void load()}>Refresh</Button>
        </div>
      </div>
      {error ? <p role="alert" className="text-sm text-destructive">{error}</p> : null}

      <div className="grid gap-4 lg:grid-cols-[1.2fr_2fr]">
        <Card>
          <CardHeader>
            <CardDescription>Listings candidates can find</CardDescription>
            <p className="text-5xl font-semibold tracking-tight">{number(listings.visible)}</p>
          </CardHeader>
          <CardContent className="grid grid-cols-2 gap-4 text-sm">
            <Stat label="Added in 7 days" value={listings.addedLast7Days} />
            <Stat label="Closed in 7 days" value={listings.closedLast7Days} />
            <Stat label="Closing within 7 days" value={listings.expiringNext7Days} />
            <Stat label="Held for duplicate review" value={listings.awaitingReview} />
          </CardContent>
        </Card>
        <Card>
          <CardHeader>
            <CardTitle>Freshness</CardTitle>
            <CardDescription>When each visible listing was last confirmed by its source. After a week, candidates see &ldquo;Status unconfirmed&rdquo;.</CardDescription>
          </CardHeader>
          <CardContent className="grid gap-4 text-sm sm:grid-cols-3">
            <Stat label="Confirmed in the last day" value={freshness.checkedLastDay} note={`${percent(freshness.checkedLastDay, freshTotal)}%`} />
            <Stat label="Confirmed this week" value={freshness.checkedLastWeek} note={`${percent(freshness.checkedLastWeek, freshTotal)}%`} />
            <Stat label="Unconfirmed for over a week" value={freshness.unconfirmed} note={`${percent(freshness.unconfirmed, freshTotal)}%`} alert={freshness.unconfirmed > 0} />
          </CardContent>
        </Card>
      </div>

      {asTable ? (
        <Card>
          <CardHeader><CardTitle>Last {data.days.length} days</CardTitle><CardDescription>Days in India time.</CardDescription></CardHeader>
          <CardContent>
            <Table>
              <TableHeader>
                <TableRow><TableHead>Day</TableHead><TableHead className="text-right">Added</TableHead><TableHead className="text-right">Closed</TableHead><TableHead className="text-right">Syncs succeeded</TableHead><TableHead className="text-right">Syncs failed</TableHead></TableRow>
              </TableHeader>
              <TableBody>
                {data.days.map((day) => (
                  <TableRow key={day.date}>
                    <TableCell>{dayLabel(day.date)}</TableCell>
                    <TableCell className="text-right tabular-nums">{day.added}</TableCell>
                    <TableCell className="text-right tabular-nums">{day.closed}</TableCell>
                    <TableCell className="text-right tabular-nums">{day.runsSucceeded}</TableCell>
                    <TableCell className="text-right tabular-nums">{day.runsFailed}</TableCell>
                  </TableRow>
                ))}
              </TableBody>
            </Table>
          </CardContent>
        </Card>
      ) : (
        <div className="grid gap-4 lg:grid-cols-2">
          <DailyChart
            title="Listings added and closed"
            description={`Per day over the last ${data.days.length} days, India time.`}
            days={data.days}
            series={[
              { key: "added", label: "Added", colour: "var(--viz-added)", total: totals.added },
              { key: "closed", label: "Closed", colour: "var(--viz-closed)", total: totals.closed },
            ]}
          />
          <DailyChart
            title="Syncs"
            description="Finished sync runs per day, including automatic retries."
            stacked
            days={data.days}
            series={[
              { key: "runsSucceeded", label: "Succeeded", colour: "var(--viz-ok)", total: totals.runsSucceeded },
              { key: "runsFailed", label: "Failed", colour: "var(--viz-failed)", total: totals.runsFailed },
            ]}
          />
        </div>
      )}

      <div className="grid gap-4 lg:grid-cols-3">
        <Card>
          <CardHeader>
            <CardTitle>Source health</CardTitle>
            <CardDescription>
              {health.attention > 0 ? `${health.attention} of ${health.total} sources need attention.` : `${health.total} sources, none needing attention.`}
            </CardDescription>
          </CardHeader>
          <CardContent>
            <ul className="space-y-2 text-sm">
              {health.rows.map((row) => (
                <li key={row.key} className="flex items-center justify-between gap-3">
                  <span className="flex items-center gap-2"><span aria-hidden className={`size-2.5 rounded-full ${toneDot[row.tone]}`} />{row.label}</span>
                  <span className="font-medium tabular-nums">{row.count}</span>
                </li>
              ))}
              {health.rows.length === 0 ? <li className="text-muted-foreground">No sources yet.</li> : null}
            </ul>
          </CardContent>
        </Card>
        <Card>
          <CardHeader><CardTitle>Visible listings by provider</CardTitle><CardDescription>A listing found on two providers counts for both.</CardDescription></CardHeader>
          <CardContent>
            {asTable ? (
              <Table>
                <TableHeader><TableRow><TableHead>Provider</TableHead><TableHead className="text-right">Sources</TableHead><TableHead className="text-right">Listings</TableHead></TableRow></TableHeader>
                <TableBody>
                  {data.providers.map((row) => (
                    <TableRow key={row.provider}><TableCell>{sourceLabel(row.provider)}</TableCell><TableCell className="text-right tabular-nums">{row.sources}</TableCell><TableCell className="text-right tabular-nums">{row.visibleListings}</TableCell></TableRow>
                  ))}
                </TableBody>
              </Table>
            ) : (
              <ul className="space-y-3 text-sm">
                {data.providers.map((row) => (
                  <li key={row.provider} className="grid grid-cols-[minmax(0,9.5rem)_1fr_auto] items-center gap-3" title={`${row.sources} source${row.sources === 1 ? "" : "s"}`}>
                    <span className="truncate">{sourceLabel(row.provider)}</span>
                    <span className="h-3">
                      {row.visibleListings > 0 ? (
                        <span className="block h-3 rounded-r bg-brand" style={{ width: `${(row.visibleListings / providerMax) * 100}%` }} />
                      ) : null}
                    </span>
                    <span className="tabular-nums">{number(row.visibleListings)}</span>
                  </li>
                ))}
                {data.providers.length === 0 ? <li className="text-muted-foreground">No sources yet.</li> : null}
              </ul>
            )}
          </CardContent>
        </Card>
        <Card>
          <CardHeader><CardTitle>Recent failed syncs</CardTitle><CardDescription>The latest failures across all sources.</CardDescription></CardHeader>
          <CardContent>
            <ul className="space-y-3 text-sm">
              {data.recentFailures.map((failure) => (
                <li key={failure.runId} className="space-y-0.5">
                  <p className="font-medium">{failure.sourceName}</p>
                  <p className="text-muted-foreground">{failure.errorSummary || "No error recorded"} · {when(failure.at)}</p>
                </li>
              ))}
              {data.recentFailures.length === 0 ? <li className="text-muted-foreground">No failed syncs.</li> : null}
            </ul>
          </CardContent>
        </Card>
      </div>
    </section>
  );
}

function Stat({ label, value, note, alert }: { label: string; value: number; note?: string; alert?: boolean }) {
  return (
    <div>
      <p className="text-muted-foreground">{label}</p>
      <p className={`text-2xl font-semibold ${alert ? "text-destructive" : ""}`}>
        {number(value)}
        {note ? <span className="ml-2 text-sm font-normal text-muted-foreground">{note}</span> : null}
      </p>
    </div>
  );
}

type Series = { key: keyof Omit<SupplyDay, "date">; label: string; colour: string; total: number };

const PLOT_HEIGHT = 140;

/** Columns per day, side by side or stacked, with one tooltip per day listing every series. */
function DailyChart({ title, description, days, series, stacked = false }: { title: string; description: string; days: SupplyDay[]; series: Series[]; stacked?: boolean }) {
  const [active, setActive] = useState<number | null>(null);
  const peak = Math.max(0, ...days.map((day) => (stacked ? series.reduce((sum, s) => sum + day[s.key], 0) : Math.max(...series.map((s) => day[s.key])))));
  const max = niceMax(peak);
  const height = (value: number) => (value / max) * PLOT_HEIGHT;
  const ticks = [max, max / 2, 0];

  return (
    // The day tooltip may rise over the header; let it show past the card's edge.
    <Card className="overflow-visible">
      <CardHeader>
        <CardTitle>{title}</CardTitle>
        <CardDescription>{description}</CardDescription>
        <ul className="flex flex-wrap gap-4 pt-1 text-sm" aria-label="Legend">
          {series.map((s) => (
            <li key={s.key} className="flex items-center gap-2">
              <span aria-hidden className="size-3 rounded-sm" style={{ background: s.colour }} />
              {s.label}
              <span className="font-medium tabular-nums">{number(s.total)}</span>
            </li>
          ))}
        </ul>
      </CardHeader>
      <CardContent>
        <div className="grid grid-cols-[2rem_1fr] gap-2">
          <div className="relative text-right text-xs tabular-nums text-muted-foreground" style={{ height: PLOT_HEIGHT }} aria-hidden>
            {ticks.map((tick) => (
              <span key={tick} className="absolute right-0 -translate-y-1/2" style={{ top: PLOT_HEIGHT - height(tick) }}>{number(Math.round(tick))}</span>
            ))}
          </div>
          <div className="relative" style={{ height: PLOT_HEIGHT }} onMouseLeave={() => setActive(null)}>
            {ticks.map((tick) => (
              <div key={tick} aria-hidden className="absolute inset-x-0 h-px" style={{ top: PLOT_HEIGHT - height(tick), background: "var(--viz-grid)" }} />
            ))}
            <div className="absolute inset-0 flex">
              {days.map((day, index) => {
                const summary = `${dayLabel(day.date)}: ${series.map((s) => `${s.label} ${day[s.key]}`).join(", ")}`;
                return (
                  <div
                    key={day.date}
                    role="img"
                    tabIndex={0}
                    aria-label={summary}
                    className={`relative flex flex-1 items-end justify-center rounded-sm outline-none focus-visible:ring-2 focus-visible:ring-ring ${active === index ? "bg-muted/70" : ""}`}
                    onMouseEnter={() => setActive(index)}
                    onFocus={() => setActive(index)}
                    onBlur={() => setActive(null)}
                  >
                    {stacked ? <Stack day={day} series={series} height={height} /> : (
                      <div className="flex w-3/4 max-w-[22px] items-end gap-0.5">
                        {series.map((s) => <Column key={s.key} value={day[s.key]} height={height(day[s.key])} colour={s.colour} />)}
                      </div>
                    )}
                    {active === index ? <Tooltip day={day} series={series} alignRight={index > days.length / 2} /> : null}
                  </div>
                );
              })}
            </div>
          </div>
          <span />
          <div className="relative h-4 text-xs text-muted-foreground" aria-hidden>
            {[0, Math.floor(days.length / 2), days.length - 1].filter((index, position, all) => index >= 0 && all.indexOf(index) === position).map((index) => (
              // Centred under its column.
              <span key={index} className="absolute -translate-x-1/2 whitespace-nowrap" style={{ left: `${((index + 0.5) / days.length) * 100}%` }}>{dayLabel(days[index].date)}</span>
            ))}
          </div>
        </div>
      </CardContent>
    </Card>
  );
}

function Column({ value, height, colour }: { value: number; height: number; colour: string }) {
  if (value === 0) return <span className="flex-1" />;
  return <span className="block flex-1 rounded-t" style={{ height: Math.max(2, height), background: colour }} />;
}

function Stack({ day, series, height }: { day: SupplyDay; series: Series[]; height: (value: number) => number }) {
  const parts = series.filter((s) => day[s.key] > 0);
  if (parts.length === 0) return null;
  return (
    // Bottom to top in series order, 2px surface gaps between parts, rounded only at the top.
    <div className="flex w-3/5 max-w-4 flex-col-reverse gap-0.5">
      {parts.map((s, index) => {
        const style: CSSProperties = { height: Math.max(2, height(day[s.key])), background: s.colour };
        return <span key={s.key} className={`block ${index === parts.length - 1 ? "rounded-t" : ""}`} style={style} />;
      })}
    </div>
  );
}

function Tooltip({ day, series, alignRight }: { day: SupplyDay; series: Series[]; alignRight: boolean }) {
  return (
    <div className={`pointer-events-none absolute bottom-full z-10 mb-2 min-w-32 rounded-md border bg-popover px-3 py-2 text-xs text-popover-foreground shadow-md ${alignRight ? "right-0" : "left-0"}`}>
      <p className="mb-1 text-muted-foreground">{dayLabel(day.date)}</p>
      {series.map((s) => (
        <p key={s.key} className="flex items-center gap-2">
          <span aria-hidden className="h-0.5 w-3 rounded" style={{ background: s.colour }} />
          <span className="font-semibold tabular-nums">{number(day[s.key])}</span>
          <span className="text-muted-foreground">{s.label}</span>
        </p>
      ))}
    </div>
  );
}
