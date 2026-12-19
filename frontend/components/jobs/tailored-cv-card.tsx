"use client";

import Link from "next/link";
import { useEffect, useRef, useState } from "react";

import { Alert, AlertDescription, AlertTitle } from "@/components/ui/alert";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Skeleton } from "@/components/ui/skeleton";
import {
  downloadTailoredCv, missingText, previewTailoredCv, tailoredCvFilename, unchangedText,
  type CvFormat, type CvSection, type TailoredCvPreview,
} from "@/lib/tailored-cv-api";

const text = (problem: unknown) => problem instanceof Error ? problem.message : "That didn't work. Try again.";

/** Builds the candidate's CV in the order that suits this listing, and shows exactly what they would send. */
export function TailoredCvCard({ jobId }: { jobId: string }) {
  const [preview, setPreview] = useState<TailoredCvPreview | null>(null);
  const [loading, setLoading] = useState(false);
  const [saving, setSaving] = useState<CvFormat | null>(null);
  const [error, setError] = useState("");
  const card = useRef<HTMLDivElement>(null);

  useEffect(() => {
    // The browser extension links here, and the card arrives after the browser has looked for it.
    if (window.location.hash === "#tailored-cv") card.current?.scrollIntoView();
  }, []);

  async function build() {
    setLoading(true);
    setError("");
    try {
      setPreview(await previewTailoredCv(jobId));
    } catch (problem) {
      setError(text(problem));
    } finally {
      setLoading(false);
    }
  }

  async function save(format: CvFormat) {
    if (!preview) return;
    setSaving(format);
    setError("");
    try {
      const url = URL.createObjectURL(await downloadTailoredCv(jobId, format));
      const link = document.createElement("a");
      link.href = url;
      link.download = tailoredCvFilename(preview, format);
      link.click();
      URL.revokeObjectURL(url);
    } catch (problem) {
      setError(text(problem));
    } finally {
      setSaving(null);
    }
  }

  const unchanged = preview ? unchangedText(preview) : null;
  const missing = preview?.cv ? missingText(preview.cv.missing) : null;

  return (
    <Card id="tailored-cv" ref={card} className="scroll-mt-20">
      <CardHeader>
        <CardTitle>CV for this job</CardTitle>
        <CardDescription>
          Puts what this listing asks for first, using only what you confirmed. Nothing is written for you, and the CV you
          uploaded stays as it is.
        </CardDescription>
      </CardHeader>
      <CardContent className="space-y-4 text-sm">
        {error ? (
          <Alert variant="destructive" aria-live="assertive">
            <AlertTitle>Something went wrong</AlertTitle>
            <AlertDescription>{error}</AlertDescription>
          </Alert>
        ) : null}

        {loading ? (
          <div className="space-y-2" aria-busy="true" aria-label="Ordering your CV">
            <Skeleton className="h-4 w-2/3" /><Skeleton className="h-40 w-full" />
          </div>
        ) : !preview ? (
          <Button variant="outline" onClick={() => void build()}>{error ? "Try again" : "Show my CV for this job"}</Button>
        ) : !preview.cv ? (
          <div className="space-y-3">
            <p>Pentalamp builds this from CV details you have confirmed, and there are none yet.</p>
            <Button asChild variant="outline"><Link href="/resume">Upload or confirm your CV</Link></Button>
          </div>
        ) : (
          <>
            <div className="space-y-2">
              <p className="font-medium">What changed</p>
              {unchanged ? <p>{unchanged}</p> : (
                <ul className="list-disc space-y-1 pl-5">{preview.cv.changes.map((change) => <li key={change}>{change}</li>)}</ul>
              )}
              {missing ? <p className="text-muted-foreground">{missing}</p> : null}
            </div>

            <article aria-label="Preview of your CV for this job" className="max-h-[32rem] space-y-4 overflow-y-auto rounded-lg border p-4" tabIndex={0}>
              <header>
                {preview.cv.fullName ? <p className="text-lg font-semibold">{preview.cv.fullName}</p> : null}
                <p className="break-words text-xs text-muted-foreground">{preview.cv.contact.join(" | ")}</p>
              </header>
              {preview.sections.map((section) => <Section key={section.heading} section={section} />)}
            </article>

            <div className="flex flex-wrap items-center gap-2">
              <Button disabled={saving !== null} onClick={() => void save("PDF")}>{saving === "PDF" ? "Making the PDF…" : "Download PDF"}</Button>
              <Button variant="outline" disabled={saving !== null} onClick={() => void save("DOCX")}>
                {saving === "DOCX" ? "Making the Word file…" : "Download Word"}
              </Button>
            </div>
            <p className="text-xs text-muted-foreground">Read it through before you send it. The Word file is easier to edit.</p>
          </>
        )}
      </CardContent>
    </Card>
  );
}

function Section({ section }: { section: CvSection }) {
  return (
    <section className="space-y-2">
      <h3 className="border-b pb-1 text-xs font-semibold uppercase tracking-wide">{section.heading}</h3>
      {section.lines.length === 1 ? <p>{section.lines[0]}</p> : null}
      {section.lines.length > 1 ? <ul className="list-disc space-y-1 pl-5">{section.lines.map((line) => <li key={line}>{line}</li>)}</ul> : null}
      {section.entries.map((entry, index) => (
        <div key={`${entry.title}-${index}`} className="space-y-1">
          <div className="flex flex-wrap justify-between gap-x-4">
            <p className="font-medium">{entry.title || entry.detail}</p>
            {entry.dates ? <p className="text-xs text-muted-foreground">{entry.dates}</p> : null}
          </div>
          {entry.title && entry.detail ? <p className="text-xs text-muted-foreground">{entry.detail}</p> : null}
          <ul className="list-disc space-y-1 break-words pl-5">
            {entry.bullets.map((point) => <li key={point}>{point}</li>)}
            {entry.technologies.length ? <li>Technologies: {entry.technologies.join(", ")}</li> : null}
            {entry.links.map((link) => <li key={link}>{link}</li>)}
          </ul>
        </div>
      ))}
    </section>
  );
}
