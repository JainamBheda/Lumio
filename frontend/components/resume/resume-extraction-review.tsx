"use client";

import { useEffect, useState } from "react";
import { useRouter } from "next/navigation";
import { toast } from "sonner";
import { AlertCircle, Check, LoaderCircle, Plus, Save, Trash2 } from "lucide-react";
import { useProfileChecked } from "@/components/app/profile-onboarding-gate";
import { Alert, AlertDescription, AlertTitle } from "@/components/ui/alert";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { Textarea } from "@/components/ui/textarea";
import { getResumeExtraction, startResumeExtraction, saveResumeReview, confirmResumeReview, type FieldValue, type ResumeExtraction, type ReviewData, reopenResumeReview, withoutBlankItems } from "@/lib/resume-extraction-api";
import { ResumeApiError } from "@/lib/resume-api";

const sections = [
  ["identity", "Identity"], ["education", "Education"], ["experience", "Experience"],
  ["projects", "Projects"], ["skills", "Skills"], ["certifications", "Certifications"],
  ["achievements", "Achievements"],
] as const;
type SectionKey = typeof sections[number][0];
type Entry = Record<string, string | string[] | null>;

function title(value: string) { return value.replace(/([A-Z])/g, " $1").replace(/^./, (c) => c.toUpperCase()); }
function entriesFor(review: ReviewData, key: SectionKey): Entry[] {
  const value = review[key];
  if (key === "skills") return (value as string[]).map((skill) => ({ skill }));
  if (key === "identity") return [value as Entry];
  return value as Entry[];
}
function copyReview(value: ReviewData): ReviewData { return structuredClone(value); }
const emptyEntry: Record<Exclude<SectionKey, "identity" | "skills">, Entry> = {
  education: { institution: "", degree: "", specialization: "", startDate: "", endDate: "", grade: "", achievements: [] },
  experience: { company: "", designation: "", employmentType: "", location: "", startDate: "", endDate: "", responsibilities: [], technologies: [], accomplishments: [] },
  projects: { name: "", description: "", role: "", technologies: [], gitHubUrl: "", demoUrl: "", contributions: [] },
  certifications: { name: "", issuingOrganization: "", issueDate: "", expiryDate: "", credentialId: "", verificationUrl: "" },
  achievements: { title: "", description: "", organization: "", date: "", verificationUrl: "" },
};
function evidenceFor(extracted: Record<string, unknown>, section: SectionKey, index: number, field: string): FieldValue | undefined {
  const value = extracted[section];
  const record = section === "identity" ? value : Array.isArray(value) ? value[index] : undefined;
  if (section === "skills" && Array.isArray(value)) return value[index] as FieldValue | undefined;
  if (!record || typeof record !== "object") return undefined;
  const found = (record as Record<string, unknown>)[field];
  if (Array.isArray(found)) return found[0] as FieldValue | undefined;
  return found && typeof found === "object" ? found as FieldValue : undefined;
}
function confidenceLabel(field?: FieldValue) {
  if (!field) return "No matching evidence";
  if (field.confidence >= 0.8) return `Higher confidence · ${Math.round(field.confidence * 100)}%`;
  return `Review suggested · ${Math.round(field.confidence * 100)}%`;
}

export function ResumeExtractionReview() {
  const router = useRouter();
  const [result, setResult] = useState<ResumeExtraction | null>(null);
  const [review, setReview] = useState<ReviewData | null>(null);
  const [busy, setBusy] = useState(true);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const checked = useProfileChecked();
  useEffect(() => {
    // Starting an extraction is a write: wait until the profile check lets this page through.
    if (!checked) return;
    let active = true;
    startResumeExtraction().catch((problem: unknown) => {
      if (problem instanceof ResumeApiError && problem.status === 404) return getResumeExtraction();
      throw problem;
    }).then((data) => { if (active) { setResult(data); setReview(copyReview(data.reviewData)); } })
      .catch((problem: unknown) => {
        if (problem instanceof ResumeApiError && problem.status === 401) { router.replace("/login"); return; }
        if (active) setError(problem instanceof ResumeApiError ? problem.message : "We couldn't load resume review.");
      }).finally(() => { if (active) setBusy(false); });
    return () => { active = false; };
  }, [checked, router]);

  function updateEntry(section: SectionKey, index: number, field: string, value: string | string[]) {
    if (!review) return;
    const next = copyReview(review);
    if (section === "skills") {
      next.skills[index] = value as string;
    } else if (section === "identity") {
      (next.identity as Entry)[field] = value;
    } else {
      (next[section] as Entry[])[index][field] = value;
    }
    setReview(next);
  }
  function add(section: SectionKey) {
    if (!review) return;
    const next = copyReview(review);
    if (section === "skills") next.skills.push("");
    else if (section !== "identity") (next[section] as Entry[]).push(structuredClone(emptyEntry[section]));
    setReview(next);
  }
  function remove(section: SectionKey, index: number) {
    if (!review) return;
    const next = copyReview(review);
    if (section === "skills") next.skills.splice(index, 1);
    else if (section === "identity") next.identity = {};
    else (next[section] as Entry[]).splice(index, 1);
    setReview(next);
  }
  async function reopen() {
    setSaving(true); setError(null);
    try {
      const data = await reopenResumeReview();
      setResult(data); setReview(copyReview(data.reviewData));
    } catch (problem: unknown) {
      setError(problem instanceof ResumeApiError ? problem.message : "We couldn't reopen your review.");
    } finally { setSaving(false); }
  }
  async function save(confirm = false) {
    if (!review) return;
    if (confirm && !window.confirm("Confirm these reviewed resume details as profile facts?")) return;
    setSaving(true); setError(null);
    try {
      const data = await saveResumeReview(withoutBlankItems(review));
      setReview(copyReview(data.reviewData));
      if (confirm) {
        const confirmed = await confirmResumeReview();
        setResult(confirmed); setReview(copyReview(confirmed.reviewData)); toast.success("Resume details confirmed");
      } else { setResult(data); toast.success("Review progress saved"); }
    } catch (problem: unknown) {
      setError(problem instanceof ResumeApiError ? problem.message : "We couldn't save your review.");
    } finally { setSaving(false); }
  }

  if (busy) return <Card aria-busy="true"><CardContent className="flex items-center gap-3 py-8 text-sm text-muted-foreground"><LoaderCircle className="size-4 animate-spin" />Loading extraction…</CardContent></Card>;
  if (error && !result) return <Alert variant="destructive"><AlertCircle /><AlertTitle>Resume review unavailable</AlertTitle><AlertDescription>{error}</AlertDescription></Alert>;
  if (!result || !review) return null;
  const confirmed = result.reviewStatus === "CONFIRMED";

  return <div className="mx-auto flex w-full max-w-4xl flex-col gap-5">
    <div className="space-y-2"><p className="text-sm font-medium text-primary">Candidate review · Schema {result.schemaVersion}</p><h1 className="text-3xl font-semibold tracking-tight">Review your resume details</h1><p className="text-sm leading-6 text-muted-foreground">Check each extracted value against its resume evidence. Nothing becomes a verified profile fact until you confirm it.</p></div>
    {error && <Alert variant="destructive"><AlertCircle /><AlertTitle>We couldn’t save that change</AlertTitle><AlertDescription>{error}</AlertDescription></Alert>}
    {result.extractionStatus !== "COMPLETED" && <Alert><AlertCircle /><AlertTitle>Some text could not be extracted</AlertTitle><AlertDescription>You can still add details below. Missing information is left blank for you to review.</AlertDescription></Alert>}
    {confirmed && <Alert><Check /><AlertTitle>Details confirmed</AlertTitle><AlertDescription>Your reviewed values were added to your candidate profile. If something is wrong you can correct it; the current details stay in use until you confirm again.</AlertDescription></Alert>}
    {confirmed && <Button type="button" variant="outline" className="self-start" disabled={saving} onClick={() => void reopen()}>Correct details</Button>}
    {sections.map(([key, label]) => {
      const rows = entriesFor(review, key);
      const isIdentity = key === "identity";
      return <Card key={key}>
        <CardHeader className="border-b"><div className="flex items-center justify-between gap-3"><div><CardTitle>{label}</CardTitle><CardDescription>{rows.length ? `${rows.length} ${rows.length === 1 ? "entry" : "entries"}` : "No information extracted"}</CardDescription></div>{!isIdentity && !confirmed && <Button type="button" variant="outline" size="sm" onClick={() => add(key)}><Plus />Add</Button>}</div></CardHeader>
        <CardContent className="space-y-4 pt-4">
          {rows.map((row, index) => <div key={`${key}-${index}`} className="rounded-lg border p-4">
            {key === "skills" ? <label className="block space-y-2 text-sm font-medium">Skill<Input value={String(row.skill ?? "")} disabled={confirmed} onChange={(event) => updateEntry(key, index, "skill", event.target.value)} /></label> : <div className="grid gap-4 sm:grid-cols-2">
              {Object.entries(row).map(([field, value]) => {
                const source = evidenceFor(result.extractedData, key, index, field);
                return <label key={field} className="block space-y-2 text-sm font-medium">{title(field)}{Array.isArray(value) ? <Textarea rows={3} value={value.join("\n")} disabled={confirmed} onChange={(event) => updateEntry(key, index, field, event.target.value.split("\n"))} placeholder="One item per line" /> : <Input value={value ?? ""} disabled={confirmed} onChange={(event) => updateEntry(key, index, field, event.target.value)} />}{source ? <span className={`block rounded-md p-2 text-xs font-normal ${source.confidence >= 0.8 ? "bg-emerald-500/10 text-emerald-800 dark:text-emerald-300" : "bg-amber-500/10 text-amber-800 dark:text-amber-300"}`}><b>{confidenceLabel(source)}</b> · “{source.evidenceSnippet}”</span> : <span className="block text-xs font-normal text-amber-700 dark:text-amber-300">No source evidence · Please review manually</span>}</label>;
              })}
              {Object.keys(row).length === 0 && <p className="text-sm text-muted-foreground">Add a field using the schema names, such as institution, degree, or startDate.</p>}
            </div>}
            {key === "skills" && evidenceFor(result.extractedData, key, index, "skill") && <p className="mt-3 rounded-md bg-amber-500/10 p-2 text-xs text-amber-800 dark:text-amber-300">{confidenceLabel(evidenceFor(result.extractedData, key, index, "skill"))} · “{evidenceFor(result.extractedData, key, index, "skill")?.evidenceSnippet}”</p>}
            {!isIdentity && !confirmed && <Button type="button" variant="ghost" size="sm" className="mt-3 text-destructive" onClick={() => remove(key, index)}><Trash2 />Remove entry</Button>}
          </div>)}
          {rows.length === 0 && <p className="text-sm text-muted-foreground">No entries yet. Add details if you want to include them.</p>}
        </CardContent>
      </Card>;
    })}
    {!confirmed && <div className="sticky bottom-4 flex flex-wrap justify-end gap-3 rounded-xl border bg-background/95 p-3 shadow-lg backdrop-blur"><Button type="button" variant="outline" onClick={() => save(false)} disabled={saving}>{saving ? <LoaderCircle className="animate-spin" /> : <Save />}Save progress</Button><Button type="button" onClick={() => save(true)} disabled={saving}>{saving ? <LoaderCircle className="animate-spin" /> : <Check />}Confirm reviewed details</Button></div>}
  </div>;
}
