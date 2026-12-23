"use client";

import { useId, useState, type FormEvent, type ReactNode } from "react";
import { Award, BookOpen, Briefcase, FolderGit2, GraduationCap, LoaderCircle, Pencil, Plus, Text, Trash2, UserRound, Wrench, type LucideIcon } from "lucide-react";

import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Textarea } from "@/components/ui/textarea";
import type { ReviewData } from "@/lib/resume-extraction-api";
import {
  checkEntries, checkEntry, CONTACT_FIELDS, countLabel, dateRange, emptyEntry, entryNoun, evidenceFor, LIST_FIELDS, MAX_LENGTH, shown,
  shownLines, skillsFrom, type Entry, type Field, type ListKey, type SectionKey,
} from "@/lib/resume-workspace";

export const SECTIONS: { key: SectionKey; title: string; icon: LucideIcon; empty: string }[] = [
  { key: "contact", title: "Contact", icon: UserRound, empty: "" },
  { key: "summary", title: "Professional summary", icon: Text, empty: "No summary on this resume. It is optional." },
  { key: "experience", title: "Experience", icon: Briefcase, empty: "No jobs or internships were found." },
  { key: "projects", title: "Projects", icon: FolderGit2, empty: "No projects were found." },
  { key: "education", title: "Education", icon: GraduationCap, empty: "No education was found." },
  { key: "skills", title: "Skills", icon: Wrench, empty: "No skills were found." },
  { key: "certifications", title: "Certifications", icon: BookOpen, empty: "No certifications were found." },
  { key: "achievements", title: "Achievements", icon: Award, empty: "No achievements were found." },
];

/** One part of the resume: what was read from the file, and a form to correct it. `onSave` resolves to a message when it failed. */
export function ResumeSectionCard({ section, review, extracted, editing, busy, onEdit, onSave }: {
  section: typeof SECTIONS[number]; review: ReviewData; extracted: Record<string, unknown>; editing: boolean; busy: boolean;
  onEdit: (open: boolean) => void; onSave: (change: Partial<ReviewData>) => Promise<string | null>;
}) {
  const { key, title, icon: Icon, empty } = section;
  const heading = useId();
  const count = countLabel(review, key);
  return (
    <section aria-labelledby={heading} className="rounded-xl border bg-card p-4 sm:p-5">
      <div className="flex items-center gap-3">
        <span className="flex size-10 shrink-0 items-center justify-center rounded-lg bg-pumpkin/20"><Icon className="size-5" aria-hidden="true" /></span>
        <div className="flex min-w-0 flex-1 flex-wrap items-center gap-x-3 gap-y-1">
          <h2 id={heading} className="font-semibold">{title}</h2>
          {count === "Nothing yet" ? <span className="text-sm text-muted-foreground">{count}</span> : count ? <Badge variant="secondary">{count}</Badge> : null}
        </div>
        {editing ? null : (
          <Button type="button" variant="outline" size="icon" aria-label={`Edit ${title.toLowerCase()}`} disabled={busy} onClick={() => onEdit(true)}>
            <Pencil aria-hidden="true" />
          </Button>
        )}
      </div>
      <div className="mt-4 text-sm">
        {editing ? <SectionForm sectionKey={key} title={title} review={review} extracted={extracted} busy={busy} onCancel={() => onEdit(false)} onSave={onSave} />
          : count === "Nothing yet" ? <p className="text-muted-foreground">{empty}</p>
          : <SectionView sectionKey={key} review={review} />}
      </div>
    </section>
  );
}

function SectionView({ sectionKey, review }: { sectionKey: SectionKey; review: ReviewData }) {
  if (sectionKey === "contact") {
    const always = new Set(["fullName", "headline", "email", "phone", "location"]);
    return (
      <dl className="grid gap-4 sm:grid-cols-2">
        {CONTACT_FIELDS.map((field) => {
          const value = field.kind === "urls" ? shownLines(review.identity[field.key]).join("\n") : shown(review.identity[field.key]);
          if (!value && !always.has(field.key)) return null;
          return (
            <div key={field.key} className="min-w-0">
              <dt className="text-xs font-medium text-muted-foreground">{field.label}</dt>
              <dd className={value ? "mt-0.5 break-words whitespace-pre-line" : "mt-0.5 text-muted-foreground"}>{value || "Not found"}</dd>
            </div>
          );
        })}
      </dl>
    );
  }
  if (sectionKey === "summary") return <p className="leading-6 break-words">{shown(review.identity.summary)}</p>;
  if (sectionKey === "skills") {
    return (
      <ul className="flex flex-wrap gap-1.5">
        {review.skills.map((skill, index) => <li key={`${skill}-${index}`} className="max-w-full rounded-full border bg-muted/40 px-2.5 py-0.5 text-xs break-words">{skill}</li>)}
      </ul>
    );
  }
  return (
    <ul className="divide-y">
      {review[sectionKey].map((entry, index) => <li key={index} className="py-4 first:pt-0 last:pb-0"><EntryView sectionKey={sectionKey} entry={entry} /></li>)}
    </ul>
  );
}

function EntryView({ sectionKey, entry }: { sectionKey: ListKey; entry: Entry }) {
  const join = (...keys: string[]) => keys.map((key) => shown(entry[key])).filter(Boolean).join(" · ");
  const view = {
    experience: { title: shown(entry.designation), detail: join("company", "employmentType", "location"), dates: dateRange(entry.startDate, entry.endDate),
      points: [...shownLines(entry.responsibilities), ...shownLines(entry.accomplishments)] },
    projects: { title: shown(entry.name), detail: join("role", "description"), dates: "", points: shownLines(entry.contributions) },
    education: { title: join("degree", "specialization"), detail: join("institution", "grade"), dates: dateRange(entry.startDate, entry.endDate), points: shownLines(entry.achievements) },
    certifications: { title: shown(entry.name), detail: join("issuingOrganization", "credentialId"), dates: dateRange(entry.issueDate, entry.expiryDate), points: [] },
    achievements: { title: shown(entry.title), detail: join("organization", "description"), dates: dateRange(entry.date, null), points: [] },
  }[sectionKey];
  const technologies = shownLines(entry.technologies);
  const links = ["gitHubUrl", "demoUrl", "verificationUrl"].map((key) => shown(entry[key])).filter(Boolean);
  return (
    <div className="min-w-0 space-y-2 break-words">
      <div className="flex flex-wrap items-baseline justify-between gap-x-4">
        <p className="font-semibold">{view.title || view.detail || "Untitled"}</p>
        {view.dates ? <p className="text-xs text-muted-foreground">{view.dates}</p> : null}
      </div>
      {view.title && view.detail ? <p className="text-muted-foreground">{view.detail}</p> : null}
      {view.points.length ? <ul className="list-disc space-y-1 pl-5 leading-6">{view.points.map((point, index) => <li key={index}>{point}</li>)}</ul> : null}
      {technologies.length ? <p className="text-xs text-muted-foreground">Technologies: {technologies.join(", ")}</p> : null}
      {links.map((link) => <p key={link} className="text-xs text-muted-foreground">{link}</p>)}
    </div>
  );
}

function SectionForm({ sectionKey, title, review, extracted, busy, onCancel, onSave }: {
  sectionKey: SectionKey; title: string; review: ReviewData; extracted: Record<string, unknown>; busy: boolean;
  onCancel: () => void; onSave: (change: Partial<ReviewData>) => Promise<string | null>;
}) {
  const id = useId();
  // Contact and summary are both kept in `identity`; a card only ever changes its own fields.
  const [entries, setEntries] = useState<Entry[]>(() => sectionKey === "contact" || sectionKey === "summary" ? [structuredClone(review.identity)]
    : sectionKey === "skills" ? [] : review[sectionKey].length ? structuredClone(review[sectionKey]) : [emptyEntry(sectionKey)]);
  const [skills, setSkills] = useState(() => review.skills.join("\n"));
  const [errors, setErrors] = useState<Record<string, string>>({});
  const [failure, setFailure] = useState("");
  const source = extracted[sectionKey === "contact" || sectionKey === "summary" ? "identity" : sectionKey];
  const list = sectionKey === "contact" || sectionKey === "summary" || sectionKey === "skills" ? null : sectionKey;
  const fields: Field[] = sectionKey === "contact" ? CONTACT_FIELDS : sectionKey === "summary" ? [{ key: "summary", label: "Summary", kind: "long" }]
    : list ? LIST_FIELDS[list] : [];

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const form = event.currentTarget;
    let found: Record<string, string> = {};
    let change: Partial<ReviewData>;
    if (sectionKey === "skills") {
      change = { skills: skillsFrom(skills) };
      if (change.skills!.length > 200) found = { skills: "Keep this to 200 skills." };
      else if (change.skills!.some((skill) => skill.length > MAX_LENGTH)) found = { skills: "Put each skill on its own line." };
    } else if (list) {
      const checked = checkEntries(list, entries);
      found = checked.errors;
      change = { [list]: checked.entries };
    } else {
      const checked = checkEntry(fields, entries[0]);
      for (const [field, message] of Object.entries(checked.errors)) found[`0.${field}`] = message;
      change = { identity: Object.fromEntries(fields.map((field) => [field.key, checked.entry[field.key]])) };
    }
    setErrors(found);
    setFailure("");
    if (Object.keys(found).length) {
      requestAnimationFrame(() => form.querySelector<HTMLElement>("[aria-invalid=true]")?.focus());
      return;
    }
    const message = await onSave(change);
    if (message) setFailure(message);
  }
  const update = (index: number, field: string, value: string | string[]) =>
    setEntries((all) => all.map((entry, at) => at === index ? { ...entry, [field]: value } : entry));

  return (
    <form className="space-y-4" noValidate onSubmit={(event) => void submit(event)} aria-label={`Edit ${title.toLowerCase()}`}>
      {sectionKey === "skills" ? (
        <FieldRow id={`${id}-skills`} label="Skills" hint="One skill per line" error={errors.skills}>
          {(props) => <Textarea {...props} rows={8} value={skills} onChange={(event) => setSkills(event.target.value)} />}
        </FieldRow>
      ) : entries.map((entry, index) => (
        <fieldset key={index} className={list ? "space-y-4 rounded-lg border p-3 sm:p-4" : "space-y-4"}>
          {list ? <legend className="px-1 text-xs font-medium text-muted-foreground">{`${entryNoun(list)[0].toUpperCase()}${entryNoun(list).slice(1)} ${index + 1}`}</legend> : null}
          <div className="grid gap-4 sm:grid-cols-2">
            {fields.map((field) => {
              const value = entry[field.key];
              const wide = field.kind === "lines" || field.kind === "long" || field.kind === "urls";
              return (
                <div key={field.key} className={wide ? "min-w-0 sm:col-span-2" : "min-w-0"}>
                  <FieldRow id={`${id}-${index}-${field.key}`} label={field.label} error={errors[`${index}.${field.key}`]}
                    hint={field.kind === "date" ? "Such as Jun 2024 or Present" : field.hint} source={typeof value === "string" ? evidenceFor(source, value) : null}>
                    {(props) => Array.isArray(value) || field.kind === "lines" || field.kind === "urls"
                      ? <Textarea {...props} rows={3} value={Array.isArray(value) ? value.join("\n") : ""} onChange={(event) => update(index, field.key, event.target.value.split("\n"))} />
                      : field.kind === "long" ? <Textarea {...props} rows={4} maxLength={MAX_LENGTH} value={value ?? ""} onChange={(event) => update(index, field.key, event.target.value)} />
                      : <Input {...props} type={field.kind === "email" ? "email" : "text"} value={value ?? ""} onChange={(event) => update(index, field.key, event.target.value)} />}
                  </FieldRow>
                </div>
              );
            })}
          </div>
          {list ? (
            <Button type="button" variant="ghost" size="sm" className="text-destructive" aria-label={`Remove ${entryNoun(list)} ${index + 1}`}
              onClick={() => { setEntries(entries.filter((_, at) => at !== index)); setErrors({}); }}><Trash2 aria-hidden="true" />Remove</Button>
          ) : null}
        </fieldset>
      ))}
      {list ? (
        <Button type="button" variant="outline" size="sm" onClick={() => setEntries([...entries, emptyEntry(list)])}><Plus aria-hidden="true" />Add {entryNoun(list)}</Button>
      ) : null}
      {failure ? <p role="alert" className="text-destructive">{failure}</p> : null}
      <div className="flex flex-wrap gap-2 border-t pt-4">
        <Button type="submit" disabled={busy}>{busy ? <LoaderCircle className="animate-spin" aria-hidden="true" /> : null}{busy ? "Saving…" : "Save"}</Button>
        <Button type="button" variant="outline" disabled={busy} onClick={onCancel}>Cancel</Button>
      </div>
    </form>
  );
}

type ControlProps = { id: string; "aria-invalid"?: true; "aria-describedby"?: string };

function FieldRow({ id, label, hint, error, source, children }: {
  id: string; label: string; hint?: string; error?: string; source?: ReturnType<typeof evidenceFor>; children: (props: ControlProps) => ReactNode;
}) {
  const described = [hint ? `${id}-hint` : "", source ? `${id}-source` : "", error ? `${id}-error` : ""].filter(Boolean).join(" ");
  return (
    <div className="space-y-1.5">
      <label htmlFor={id} className="text-sm font-medium">{label}</label>
      {children({ id, "aria-invalid": error ? true : undefined, "aria-describedby": described || undefined })}
      {error ? <p id={`${id}-error`} className="text-xs text-destructive">{error}</p> : null}
      {hint ? <p id={`${id}-hint`} className="text-xs text-muted-foreground">{hint}</p> : null}
      {source ? (
        <p id={`${id}-source`} className="text-xs break-words text-muted-foreground">
          {source.validationStatus === "NEEDS_REVIEW" ? <mark className="mr-1 rounded bg-amber/30 px-1 text-foreground">Please check</mark> : null}
          Read from “{source.evidenceSnippet}”
        </p>
      ) : null}
    </div>
  );
}
