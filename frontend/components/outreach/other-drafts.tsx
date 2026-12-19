"use client";

import { useState } from "react";

import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { Textarea } from "@/components/ui/textarea";
import { editDraft, generateDraft, regenerateDraft, type OutreachOptions } from "@/lib/career-api";
import { removeDraft, type OutreachDraft } from "@/lib/outreach-api";
import type { Run } from "@/components/outreach/email-draft-card";
import { WritingLines } from "@/components/outreach/writing";

const TYPES: [string, string][] = [
  ["COVER_LETTER", "Cover letter"],
  ["REFERRAL_REQUEST", "Referral request"],
  ["LINKEDIN_NOTE", "LinkedIn connection note"],
  ["FOLLOW_UP", "Follow-up"],
  ["EMAIL", "Plain application email"],
];
const typeName = (value: string) => TYPES.find(([key]) => key === value)?.[1] ?? value;

/** Drafts written on request (cover letters, notes, follow-ups): no address, no credits, copy and use them yourself. */
export function OtherDrafts({ drafts, jobs, options, pending, run }: {
  /** Null while they load. */
  jobs: { id: string; title: string; company: string }[] | null;
  drafts: OutreachDraft[]; options: OutreachOptions | null; pending: boolean; run: Run;
}) {
  const [jobId, setJobId] = useState("");
  const [draftType, setDraftType] = useState("COVER_LETTER");
  const [useAi, setUseAi] = useState(false);
  const [consent, setConsent] = useState(false);
  // The type being written right now.
  const [creating, setCreating] = useState<string | null>(null);
  const ai = options?.available === true;

  // Each type shares different details with the AI provider, so consent is asked again.
  function chooseType(type: string) {
    setDraftType(type);
    setConsent(false);
  }

  async function create() {
    setCreating(draftType);
    await run(() => generateDraft(jobId, draftType, useAi && ai, consent) as Promise<OutreachDraft>, "Draft created.");
    setCreating(null);
  }

  return (
    <section className="space-y-4" aria-labelledby="other-drafts">
      <div>
        <h2 id="other-drafts" className="text-lg font-semibold">Write something else</h2>
        <p className="text-sm text-muted-foreground">Cover letters, referral requests, LinkedIn notes and follow-ups. These are free; copy them and use them yourself.</p>
      </div>
      <Card>
        <CardHeader>
          <CardTitle>New draft</CardTitle>
          <CardDescription>Built from the details you confirmed. Check every line before using it.</CardDescription>
        </CardHeader>
        <CardContent className="space-y-3 text-sm">
          <div className="grid gap-3 sm:grid-cols-2">
            <label className="grid gap-1">Job
              <select className="h-9 rounded-lg border border-input bg-card px-3 disabled:opacity-60" value={jobId} disabled={jobs === null}
                onChange={(e) => setJobId(e.target.value)}>
                <option value="">{jobs === null ? "Loading jobs…" : "Choose a job"}</option>
                {(jobs ?? []).map((job) => <option key={job.id} value={job.id}>{job.title} · {job.company}</option>)}
              </select>
            </label>
            <label className="grid gap-1">Type
              <select className="h-9 rounded-lg border border-input bg-card px-3" value={draftType} onChange={(e) => chooseType(e.target.value)}>
                {TYPES.map(([value, label]) => <option key={value} value={value}>{label}</option>)}
              </select>
            </label>
          </div>
          {ai ? (
            <div className="space-y-2 rounded-lg border p-3">
              <label className="flex items-center gap-2"><input type="checkbox" checked={useAi} onChange={(e) => setUseAi(e.target.checked)} />Write with AI ({options.remaining} left this month)</label>
              {useAi ? (
                <label className="flex items-start gap-2"><input type="checkbox" className="mt-1" checked={consent} onChange={(e) => setConsent(e.target.checked)} />
                  <span>
                    {draftType === "REFERRAL_REQUEST"
                      ? "Send my name, degree, field, institution, graduation year, experience, employers, roles, confirmed skills, results, project names"
                      : "Send my name, degree, graduation year, confirmed skills, project names"} and this job&apos;s public details to {options.provider} for this draft.
                  </span>
                </label>
              ) : null}
            </div>
          ) : <p className="text-muted-foreground">AI writing is off. Drafts are built from a template and share nothing outside Pentalamp.</p>}
          <Button disabled={pending || !jobId || (useAi && !consent)}
            onClick={() => void create()}>
            {creating ? "Writing…" : "Create draft"}
          </Button>
        </CardContent>
      </Card>
      {creating ? (
        <Card>
          <CardHeader><CardTitle role="status">Writing your {typeName(creating).replace(/^(?!LinkedIn)./, (first) => first.toLowerCase())}…</CardTitle></CardHeader>
          <CardContent><WritingLines /></CardContent>
        </Card>
      ) : null}
      {drafts.map((draft) => (
        <OtherDraftCard key={`${draft.id}:${draft.updatedAt}`} draft={draft} pending={pending} run={run} />
      ))}
    </section>
  );
}

function OtherDraftCard({ draft, pending, run }: { draft: OutreachDraft; pending: boolean; run: Run }) {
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
        <CardTitle>{typeName(draft.draftType)} · {draft.jobTitle} at {draft.company}</CardTitle>
        <CardDescription>
          Version {draft.version} · {draft.generator === "AI" ? `Written with AI (${draft.aiModel})` : "From a template"} · {new Date(draft.createdAt).toLocaleString()}
        </CardDescription>
      </CardHeader>
      <CardContent className="space-y-3">
        {draft.notice ? <p role="status" className="text-sm text-warning">{draft.notice}</p> : null}
        {draft.subject !== null ? <Input aria-label="Subject" maxLength={200} value={subject} onChange={(e) => setSubject(e.target.value)} /> : null}
        <Textarea aria-label="Draft text" rows={draft.draftType === "LINKEDIN_NOTE" ? 4 : 10} maxLength={limit} value={content} onChange={(e) => setContent(e.target.value)} />
        <p className="text-xs text-muted-foreground">{content.length} of {limit} characters. Replace anything in [brackets].</p>
        <div className="flex flex-wrap items-center gap-2">
          <Button size="sm" onClick={() => void copy()}>Copy</Button>
          <Button size="sm" variant="outline" disabled={pending || !content.trim() || (content === draft.content && subject === (draft.subject ?? ""))}
            onClick={() => void run(() => editDraft(draft.id, content, subject) as Promise<OutreachDraft>, "Edits saved.")}>Save edits</Button>
          <Button size="sm" variant="outline" disabled={pending} onClick={() => void run(() => regenerateDraft(draft.id) as Promise<OutreachDraft>)}>New template version</Button>
          <Button size="sm" variant="ghost" disabled={pending} onClick={() => void run(() => removeDraft(draft.id), "Removed.")}>Delete</Button>
          {copied ? <span role="status" className="text-xs text-muted-foreground">{copied}</span> : null}
        </div>
      </CardContent>
    </Card>
  );
}
