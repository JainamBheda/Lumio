"use client";

import { useCallback, useEffect, useState } from "react";

import { ErrorState } from "@/components/common/error-state";
import { LoadingPanel } from "@/components/common/loading-panel";
import { PageHeader } from "@/components/common/page-header";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { Textarea } from "@/components/ui/textarea";
import {
  deleteDraft,
  drafts,
  editDraft,
  generateDraft,
  outreachOptions,
  regenerateDraft,
  searchJobs,
  type Draft,
  type Job,
  type OutreachOptions,
} from "@/lib/career-api";

const TYPES: [string, string][] = [
  ["EMAIL", "Application email"],
  ["COVER_LETTER", "Cover letter"],
  ["REFERRAL_REQUEST", "Referral request"],
  ["LINKEDIN_NOTE", "LinkedIn connection note"],
  ["FOLLOW_UP", "Follow-up"],
];
const typeName = (value: string) => TYPES.find(([key]) => key === value)?.[1] ?? value;

export default function OutreachPage() {
  const [items, setItems] = useState<Draft[]>([]);
  const [jobs, setJobs] = useState<Job[]>([]);
  const [options, setOptions] = useState<OutreachOptions | null>(null);
  const [jobId, setJobId] = useState("");
  const [draftType, setDraftType] = useState("EMAIL");
  const [useAi, setUseAi] = useState(false);
  const [consent, setConsent] = useState(false);
  const [loading, setLoading] = useState(true);
  const [pending, setPending] = useState(false);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");

  const load = useCallback(async () => {
    try {
      const [saved, available, ai] = await Promise.all([drafts(), searchJobs({ sort: "BEST_MATCH", size: 50 }), outreachOptions()]);
      setItems(saved);
      setJobs(available.items);
      setOptions(ai);
      setError("");
    } catch (problem) {
      setError(problem instanceof Error ? problem.message : "Couldn't load drafts.");
    } finally {
      setLoading(false);
    }
  }, []);
  useEffect(() => {
    const timer = setTimeout(() => void load(), 0);
    return () => clearTimeout(timer);
  }, [load]);

  async function run(action: () => Promise<Draft | void>) {
    setPending(true);
    setError("");
    setNotice("");
    try {
      const draft = await action();
      if (draft?.notice) setNotice(draft.notice);
      await load();
    } catch (problem) {
      setError(problem instanceof Error ? problem.message : "That could not be completed.");
    }
    setPending(false);
  }

  const ai = options?.available === true;

  return (
    <div className="space-y-5">
      <PageHeader eyebrow="Draft only" title="Outreach" description="Create a message, edit it and copy it. Lumio never sends anything." />
      {error ? <ErrorState title="Outreach could not be completed" description={error} /> : null}

      <Card>
        <CardHeader>
          <CardTitle>New draft</CardTitle>
          <CardDescription>Built from the details you confirmed. Check every line before sending.</CardDescription>
        </CardHeader>
        <CardContent className="space-y-3 text-sm">
          <div className="grid gap-3 sm:grid-cols-2">
            <label className="grid gap-1">Job
              <select className="h-9 rounded-lg border border-input bg-background px-3" value={jobId} onChange={(e) => setJobId(e.target.value)}>
                <option value="">Choose a job</option>
                {jobs.map((job) => <option key={job.id} value={job.id}>{job.title} · {job.company}</option>)}
              </select>
            </label>
            <label className="grid gap-1">Type
              <select className="h-9 rounded-lg border border-input bg-background px-3" value={draftType} onChange={(e) => setDraftType(e.target.value)}>
                {TYPES.map(([value, label]) => <option key={value} value={value}>{label}</option>)}
              </select>
            </label>
          </div>
          {ai ? (
            <div className="space-y-2 rounded-lg border p-3">
              <label className="flex items-center gap-2"><input type="checkbox" checked={useAi} onChange={(e) => setUseAi(e.target.checked)} />Write with AI ({options.remaining} left this month)</label>
              {useAi ? (
                <label className="flex items-start gap-2"><input type="checkbox" className="mt-1" checked={consent} onChange={(e) => setConsent(e.target.checked)} />
                  <span>Send my name, degree, graduation year, confirmed skills, project names and this job&apos;s public details to {options.provider} for this draft.</span>
                </label>
              ) : null}
            </div>
          ) : <p className="text-muted-foreground">AI writing is off. Drafts are built from a template and share nothing outside Lumio.</p>}
          <Button disabled={pending || !jobId || (useAi && !consent)} onClick={() => void run(() => generateDraft(jobId, draftType, useAi && ai, consent))}>{pending ? "Working…" : "Create draft"}</Button>
          {notice ? <p role="status" className="text-amber-700 dark:text-amber-300">{notice}</p> : null}
        </CardContent>
      </Card>

      {loading ? <LoadingPanel /> : items.length === 0 ? (
        <Card><CardHeader><CardTitle>No drafts yet</CardTitle><CardDescription>Your drafts appear here to edit and copy.</CardDescription></CardHeader></Card>
      ) : (
        <section className="grid gap-4">
          {items.map((draft) => (
            <DraftCard key={`${draft.id}:${draft.updatedAt}`} draft={draft} job={jobs.find((j) => j.id === draft.jobId)} pending={pending} run={run} />
          ))}
        </section>
      )}
    </div>
  );
}

function DraftCard({ draft, job, pending, run }: { draft: Draft; job?: Job; pending: boolean; run: (action: () => Promise<Draft | void>) => Promise<void> }) {
  const [content, setContent] = useState(draft.content);
  const [subject, setSubject] = useState(draft.subject ?? "");
  const [copied, setCopied] = useState("");
  const limit = draft.draftType === "LINKEDIN_NOTE" ? 300 : 8000;

  async function copy() {
    try {
      await navigator.clipboard.writeText(subject ? `Subject: ${subject}\n\n${content}` : content);
      setCopied("Copied.");
    } catch {
      setCopied("Select the text and copy it.");
    }
  }

  return (
    <Card>
      <CardHeader>
        <CardTitle>{typeName(draft.draftType)}{job ? ` · ${job.company}` : ""}</CardTitle>
        <CardDescription>
          Version {draft.version} · {draft.generator === "AI" ? `Written with AI (${draft.aiModel})` : "From a template"} · {new Date(draft.createdAt).toLocaleString()}
        </CardDescription>
      </CardHeader>
      <CardContent className="space-y-3">
        {draft.subject !== null ? <Input aria-label="Subject" maxLength={200} value={subject} onChange={(e) => setSubject(e.target.value)} /> : null}
        <Textarea aria-label="Draft text" rows={draft.draftType === "LINKEDIN_NOTE" ? 4 : 10} maxLength={limit} value={content} onChange={(e) => setContent(e.target.value)} />
        <p className="text-xs text-muted-foreground">{content.length} of {limit} characters. Replace anything in [brackets].</p>
        <div className="flex flex-wrap items-center gap-2">
          <Button size="sm" onClick={() => void copy()}>Copy</Button>
          <Button size="sm" variant="outline" disabled={pending || !content.trim() || (content === draft.content && subject === (draft.subject ?? ""))} onClick={() => void run(() => editDraft(draft.id, content, subject))}>Save edits</Button>
          <Button size="sm" variant="outline" disabled={pending} onClick={() => void run(() => regenerateDraft(draft.id))}>New template version</Button>
          <Button size="sm" variant="ghost" disabled={pending} onClick={() => void run(() => deleteDraft(draft.id))}>Delete</Button>
          {copied ? <span role="status" className="text-xs text-muted-foreground">{copied}</span> : null}
        </div>
      </CardContent>
    </Card>
  );
}
