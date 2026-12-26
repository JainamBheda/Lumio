"use client";

import Link from "next/link";
import { useCallback, useEffect, useState, type FormEvent } from "react";

import { ErrorState } from "@/components/common/error-state";
import { LoadingPanel } from "@/components/common/loading-panel";
import { PageHeader } from "@/components/common/page-header";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { Textarea } from "@/components/ui/textarea";
import {
  applications,
  completeReminder,
  createReminder,
  deleteApplication,
  deleteReminder,
  reminders,
  snoozeReminder,
  undoApplication,
  updateApplication,
  type Application,
  type AppStage,
  type Reminder,
} from "@/lib/career-api";
import { pageCache } from "@/lib/page-cache";
import { formatInZone, localInputToIso, toLocalInput } from "@/lib/time";

type Tracker = { apps: Application[]; list: Reminder[] };

const stages: AppStage[] = ["SAVED", "PREPARING", "APPLIED", "ASSESSMENT", "INTERVIEW", "OFFER", "REJECTED", "WITHDRAWN", "CLOSED_NO_RESPONSE"];
const stageName = (stage: string) => stage.replaceAll("_", " ").toLowerCase().replace(/^./, (c) => c.toUpperCase());
const tomorrow = () => new Date(Date.now() + 24 * 60 * 60 * 1000);

export default function ApplicationsPage() {
  const [items, setItems] = useState<Application[]>(() => pageCache.get<Tracker>("applications")?.apps ?? []);
  const [due, setDue] = useState<Reminder[]>(() => pageCache.get<Tracker>("applications")?.list ?? []);
  const [loading, setLoading] = useState(() => pageCache.get("applications") === null);
  const [error, setError] = useState("");
  const [pending, setPending] = useState("");
  const [filter, setFilter] = useState("");
  const [view, setView] = useState<"list" | "board">("list");

  const load = useCallback(async () => {
    try {
      const { apps, list } = await pageCache.load<Tracker>("applications", async () => {
        const [apps, list] = await Promise.all([applications(), reminders()]);
        return { apps, list };
      });
      setItems(apps);
      setDue(list);
      setError("");
    } catch (problem) {
      setError(problem instanceof Error ? problem.message : "Couldn't load applications.");
    } finally {
      setLoading(false);
    }
  }, []);
  useEffect(() => {
    const timer = setTimeout(() => void load(), 0);
    return () => clearTimeout(timer);
  }, [load]);

  /** Runs a change and reloads, so history, allowed stages and reminders stay accurate. */
  async function run(key: string, action: () => Promise<unknown>) {
    setPending(key);
    try {
      await action();
      await load();
    } catch (problem) {
      setError(problem instanceof Error ? problem.message : "That change could not be saved.");
    }
    setPending("");
  }

  const shown = filter ? items.filter((item) => item.stage === filter) : items;
  const row = (item: Application) => (
    <ApplicationCard key={item.id} item={item} reminders={due.filter((r) => r.applicationId === item.id)} busy={pending === item.id} run={run} />
  );

  return (
    <div className="space-y-5">
      <PageHeader eyebrow="Your progress" title="Applications" description="Track the stages you control. Pentalamp never submits an application for you." actions={<Button asChild variant="outline"><Link href="/jobs">Find jobs</Link></Button>} />
      {error ? <ErrorState title="Application update failed" description={error} retry={<Button variant="outline" onClick={() => void load()}>Refresh</Button>} /> : null}
      <div className="flex flex-wrap items-center gap-3 text-sm">
        <label className="flex items-center gap-2">
          Stage
          <select className="h-9 rounded-lg border border-input bg-card px-3" value={filter} onChange={(e) => setFilter(e.target.value)}>
            <option value="">All ({items.length})</option>
            {stages.map((stage) => <option key={stage} value={stage}>{stageName(stage)} ({items.filter((i) => i.stage === stage).length})</option>)}
          </select>
        </label>
        <div role="group" aria-label="View" className="flex gap-1">
          <Button size="sm" variant={view === "list" ? "secondary" : "ghost"} aria-pressed={view === "list"} onClick={() => setView("list")}>List</Button>
          <Button size="sm" variant={view === "board" ? "secondary" : "ghost"} aria-pressed={view === "board"} onClick={() => setView("board")}>Board</Button>
        </div>
      </div>
      {loading ? <LoadingPanel /> : shown.length === 0 ? (
        <Card>
          <CardHeader>
            <CardTitle>{items.length ? "Nothing in this stage" : "No applications tracked"}</CardTitle>
            <CardDescription>{items.length ? "Choose another stage." : "Emails you send from Outreach are added here. For any other application, open the job and choose Track application."}</CardDescription>
          </CardHeader>
          {items.length ? null : <CardContent><Button asChild><Link href="/jobs">Browse jobs</Link></Button></CardContent>}
        </Card>
      ) : view === "list" ? (
        <section className="grid gap-4">{shown.map(row)}</section>
      ) : (
        <section className="flex gap-3 overflow-x-auto pb-2">
          {stages.filter((stage) => shown.some((item) => item.stage === stage)).map((stage) => (
            <div key={stage} className="w-80 shrink-0 space-y-3">
              <h2 className="text-sm font-semibold">{stageName(stage)}</h2>
              {shown.filter((item) => item.stage === stage).map(row)}
            </div>
          ))}
        </section>
      )}
    </div>
  );
}

function ApplicationCard({ item, reminders: list, busy, run }: {
  item: Application;
  reminders: Reminder[];
  busy: boolean;
  run: (key: string, action: () => Promise<unknown>) => Promise<void>;
}) {
  const [notes, setNotes] = useState(item.notes ?? "");
  const [when, setWhen] = useState(() => toLocalInput(tomorrow()));
  const [about, setAbout] = useState("Follow up");
  const job = item.job.job;
  const act = (action: () => Promise<unknown>) => void run(item.id, action);

  function remind(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const dueAt = localInputToIso(when);
    if (!dueAt) return;
    act(() => createReminder({ applicationId: item.id, dueAt, timezone: Intl.DateTimeFormat().resolvedOptions().timeZone, note: about }));
  }

  return (
    <Card>
      <CardHeader>
        <CardTitle><Link className="hover:underline" href={`/jobs/${job.id}`}>{job.title}</Link></CardTitle>
        <CardDescription>
          {job.company}{item.appliedAt ? ` · Applied ${new Date(item.appliedAt).toLocaleDateString()}` : ""}{job.status === "CLOSED" ? " · Listing closed" : ""}
        </CardDescription>
      </CardHeader>
      <CardContent className="space-y-3 text-sm">
        <div className="flex flex-wrap items-end gap-2">
          <label className="grid gap-1">
            Stage
            <select aria-label={`Stage for ${job.title}`} disabled={busy || item.allowedStages.length === 0} className="h-9 rounded-lg border border-input bg-card px-3" value={item.stage} onChange={(e) => act(() => updateApplication(item.id, e.target.value as AppStage))}>
              {[item.stage, ...item.allowedStages].map((stage) => <option key={stage} value={stage}>{stageName(stage)}</option>)}
            </select>
          </label>
          {item.canUndo ? <Button size="sm" variant="outline" disabled={busy} onClick={() => act(() => undoApplication(item.id))}>Undo last change</Button> : null}
          <Button size="sm" variant="ghost" disabled={busy} onClick={() => { if (window.confirm("Remove this application and its history?")) act(() => deleteApplication(item.id)); }}>Remove</Button>
        </div>

        <details>
          <summary className="cursor-pointer font-medium">Notes{item.notes ? " ·  saved" : ""}</summary>
          <div className="mt-2 space-y-2">
            <Textarea rows={3} maxLength={4000} aria-label={`Notes for ${job.title}`} value={notes} onChange={(e) => setNotes(e.target.value)} />
            <Button size="sm" disabled={busy || notes === (item.notes ?? "")} onClick={() => act(() => updateApplication(item.id, item.stage, notes))}>Save notes</Button>
          </div>
        </details>

        <details open={list.some((r) => r.status !== "COMPLETED")}>
          <summary className="cursor-pointer font-medium">Reminders ({list.filter((r) => r.status !== "COMPLETED").length})</summary>
          <ul className="mt-2 space-y-2">
            {list.map((reminder) => (
              <li key={reminder.id} className="space-y-1 rounded-lg border p-2">
                <p>{reminder.note || "Follow up"}</p>
                <p className="text-xs text-muted-foreground">{formatInZone(reminder.snoozedUntil ?? reminder.dueAt, reminder.timezone)} · {reminder.status.toLowerCase()}</p>
                <div className="flex flex-wrap gap-2">
                  {reminder.status !== "COMPLETED" ? (
                    <>
                      <Button size="sm" disabled={busy} onClick={() => act(() => completeReminder(reminder.id))}>Done</Button>
                      <Button size="sm" variant="outline" disabled={busy} onClick={() => act(() => snoozeReminder(reminder.id, tomorrow().toISOString()))}>Snooze 1 day</Button>
                    </>
                  ) : null}
                  <Button size="sm" variant="ghost" disabled={busy} onClick={() => act(() => deleteReminder(reminder.id))}>Delete</Button>
                </div>
              </li>
            ))}
          </ul>
          <form onSubmit={remind} className="mt-2 grid gap-2">
            <Input type="datetime-local" required aria-label="Reminder date and time" value={when} onChange={(e) => setWhen(e.target.value)} />
            <Input maxLength={500} aria-label="Reminder note" value={about} onChange={(e) => setAbout(e.target.value)} />
            <Button size="sm" type="submit" variant="outline" disabled={busy}>Add reminder</Button>
          </form>
        </details>

        <details>
          <summary className="cursor-pointer font-medium">History ({item.history.length})</summary>
          <ul className="mt-2 space-y-1 text-muted-foreground">
            {item.history.map((event) => <li key={event.id}>{stageName(event.toStage)} · {new Date(event.createdAt).toLocaleString()}{event.note ? ` · ${event.note}` : ""}</li>)}
          </ul>
        </details>
      </CardContent>
    </Card>
  );
}
