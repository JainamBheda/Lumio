"use client";

import { useCallback, useEffect, useState } from "react";

import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import {
  contactReports,
  jobReports,
  productEvents,
  resolveContactReport,
  resolveJobReport,
  type ContactReport,
  type EventCount,
  type JobReport,
} from "@/lib/career-api";

export function Moderation() {
  const [jobs, setJobs] = useState<JobReport[]>([]);
  const [contacts, setContacts] = useState<ContactReport[]>([]);
  const [events, setEvents] = useState<EventCount[]>([]);
  const [error, setError] = useState("");

  const load = useCallback(async () => {
    try {
      const [j, c, e] = await Promise.all([jobReports(), contactReports(), productEvents()]);
      setJobs(j);
      setContacts(c);
      setEvents(e);
      setError("");
    } catch (problem) {
      setError(problem instanceof Error ? problem.message : "Reports are unavailable.");
    }
  }, []);
  useEffect(() => {
    const timer = setTimeout(() => void load(), 0);
    return () => clearTimeout(timer);
  }, [load]);

  async function resolve(action: () => Promise<void>) {
    try {
      await action();
      await load();
    } catch (problem) {
      setError(problem instanceof Error ? problem.message : "The report could not be resolved.");
    }
  }

  return (
    <>
      <Card>
        <CardHeader><CardTitle>Reports from candidates</CardTitle><CardDescription>Removing a contact deletes its details permanently.</CardDescription></CardHeader>
        <CardContent className="space-y-3 text-sm">
          {error ? <p role="alert" className="text-destructive">{error}</p> : null}
          {jobs.length + contacts.length === 0 ? <p className="text-muted-foreground">No open reports.</p> : null}
          {jobs.map((report) => (
            <div key={report.id} className="flex flex-wrap items-center justify-between gap-3 rounded-lg border p-3">
              <div>
                <p className="font-medium">Listing: {report.title}</p>
                <p className="text-muted-foreground">{report.reason.toLowerCase()}{report.note ? ` · ${report.note}` : ""}</p>
                <a className="text-primary underline" href={report.sourceUrl} target="_blank" rel="noreferrer">Original listing</a>
              </div>
              <div className="flex gap-2">
                <Button size="sm" variant="destructive" onClick={() => void resolve(() => resolveJobReport(report.id, true))}>Close listing</Button>
                <Button size="sm" variant="outline" onClick={() => void resolve(() => resolveJobReport(report.id, false))}>Dismiss</Button>
              </div>
            </div>
          ))}
          {contacts.map((report) => (
            <div key={report.id} className="flex flex-wrap items-center justify-between gap-3 rounded-lg border p-3">
              <div>
                <p className="font-medium">Contact: {report.contact ?? "already removed"}{report.company ? ` · ${report.company}` : ""}</p>
                <p className="text-muted-foreground">{report.reason.toLowerCase()}{report.note ? ` · ${report.note}` : ""}</p>
              </div>
              <div className="flex gap-2">
                <Button size="sm" variant="destructive" onClick={() => void resolve(() => resolveContactReport(report.id, true))}>Remove contact</Button>
                <Button size="sm" variant="outline" onClick={() => void resolve(() => resolveContactReport(report.id, false))}>Dismiss</Button>
              </div>
            </div>
          ))}
        </CardContent>
      </Card>
      <Card>
        <CardHeader><CardTitle>Product use, last 30 days</CardTitle><CardDescription>Counts of events only. No content is recorded.</CardDescription></CardHeader>
        <CardContent>
          {events.length === 0 ? <p className="text-sm text-muted-foreground">No events yet.</p> : (
            <table className="w-full text-sm">
              <thead><tr className="text-left text-muted-foreground"><th className="py-1">Event</th><th>Times</th><th>Accounts</th></tr></thead>
              <tbody>{events.map((e) => <tr key={e.name} className="border-t"><td className="py-1">{e.name.replaceAll("_", " ").toLowerCase()}</td><td>{e.total}</td><td>{e.accounts}</td></tr>)}</tbody>
            </table>
          )}
        </CardContent>
      </Card>
    </>
  );
}
