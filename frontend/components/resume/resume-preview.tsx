"use client";

import { useEffect, useState } from "react";
import { FileText, ZoomIn, ZoomOut } from "lucide-react";

import { PdfPages } from "@/components/resume/pdf-pages";
import { Button } from "@/components/ui/button";
import { Skeleton } from "@/components/ui/skeleton";
import { downloadResume, type ResumeMetadata } from "@/lib/resume-api";
import { downloadDesignedCv, lookKey, type CvLook } from "@/lib/resume-design-api";
import { cn } from "@/lib/utils";

export type PreviewKind = "original" | "designed";
const ZOOMS = [0.5, 0.75, 1, 1.25, 1.5, 2];

/** `version` changes when the confirmed details do; it is null until there are any for this file. */
export function ResumePreview({ resume, kind, look, version, onKind }: {
  resume: ResumeMetadata; kind: PreviewKind; look: CvLook; version: string | null; onKind: (kind: PreviewKind) => void;
}) {
  const [zoom, setZoom] = useState(2);
  const [attempt, setAttempt] = useState(0);
  const [loaded, setLoaded] = useState<{ key: string; file?: Blob; error?: string } | null>(null);
  const [pages, setPages] = useState<{ key: string; count: number } | null>(null);
  const { layout, accent } = look;

  const wordFile = kind === "original" && resume.fileExtension === "docx";
  const unconfirmed = kind === "designed" && version === null;
  const key = `${kind === "original" ? `original:${resume.id}:${resume.updatedAt}` : `designed:${version}:${lookKey(look)}`}:${attempt}`;
  const needed = !wordFile && !unconfirmed;

  useEffect(() => {
    if (!needed) return;
    let active = true;
    (kind === "original" ? downloadResume() : downloadDesignedCv({ layout, accent }, "PDF"))
      .then((file) => { if (active) setLoaded({ key, file }); })
      .catch((problem: unknown) => {
        if (active) setLoaded({ key, error: problem instanceof Error ? problem.message : "The preview could not be loaded." });
      });
    return () => { active = false; };
  }, [accent, key, kind, layout, needed]);

  const current = loaded?.key === key ? loaded : null;
  const count = pages?.key === key ? pages.count : null;

  return (
    <section aria-label="Resume preview" className="rounded-xl border bg-card">
      <div className="space-y-2 border-b p-3">
        <div className="flex flex-wrap items-center gap-2">
          <div role="group" aria-label="Which version to show" className="flex rounded-lg bg-muted p-0.5">
            {(["original", "designed"] as const).map((option) => (
              <button key={option} type="button" aria-pressed={kind === option} onClick={() => onKind(option)}
                className={cn("rounded-md px-3 py-1 text-sm font-medium", kind === option ? "bg-background text-foreground shadow-sm" : "text-muted-foreground hover:text-foreground")}>
                {option === "original" ? "Original" : "Designed"}
              </button>
            ))}
          </div>
          <p className="text-sm text-muted-foreground" aria-live="polite">{needed && count ? `${count} ${count === 1 ? "page" : "pages"}` : ""}</p>
          <div className="ml-auto flex items-center gap-1">
            <Button type="button" variant="ghost" size="icon-sm" aria-label="Zoom out" disabled={!needed || zoom === 0} onClick={() => setZoom(zoom - 1)}><ZoomOut aria-hidden="true" /></Button>
            <span className="w-11 text-center text-sm tabular-nums text-muted-foreground" aria-live="polite">{ZOOMS[zoom] * 100}%</span>
            <Button type="button" variant="ghost" size="icon-sm" aria-label="Zoom in" disabled={!needed || zoom === ZOOMS.length - 1} onClick={() => setZoom(zoom + 1)}><ZoomIn aria-hidden="true" /></Button>
          </div>
        </div>
        <p className="text-xs text-muted-foreground">
          {kind === "original" ? "The file you uploaded. This is the one that goes with your emails."
            : "Your confirmed details in the design you picked. Download it to use it; your emails still attach the original."}
        </p>
      </div>
      <div className="max-h-[70dvh] min-h-64 overflow-auto rounded-b-xl bg-muted/60 p-3 sm:p-4 lg:max-h-[calc(100dvh-12rem)]" tabIndex={0} role="region" aria-label="Preview pages">
        {wordFile ? (
          <Note title="Word files can't be shown here">Open yours with Download, or switch to Designed to see your confirmed details as a PDF.</Note>
        ) : unconfirmed ? (
          <Note title="Confirm your details first">The designed version is built only from details you have checked, so nothing we misread ends up in it.</Note>
        ) : current?.error ? (
          <Note title="We couldn't show this preview" alert>
            {current.error}
            <Button type="button" variant="outline" size="sm" className="mx-auto mt-3 flex" onClick={() => setAttempt(attempt + 1)}>Try again</Button>
          </Note>
        ) : (
          <>
            {count === null ? <Skeleton className="aspect-[1/1.414] w-full" role="status" aria-label="Loading the preview" /> : null}
            {current?.file ? (
              <div className={count === null ? "h-0 overflow-hidden" : undefined}>
                <PdfPages key={key} file={current.file} zoom={ZOOMS[zoom]} label={kind === "original" ? "Your uploaded resume" : "Your designed resume"}
                  onPages={(total) => setPages({ key, count: total })}
                  onError={() => setLoaded({ key, error: "The file could not be drawn. You can still download it." })} />
              </div>
            ) : null}
          </>
        )}
      </div>
    </section>
  );
}

function Note({ title, alert, children }: { title: string; alert?: boolean; children: React.ReactNode }) {
  return (
    <div role={alert ? "alert" : undefined} className="mx-auto max-w-sm py-12 text-center text-sm text-muted-foreground">
      <FileText className="mx-auto mb-3 size-8" aria-hidden="true" />
      <p className="font-medium text-foreground">{title}</p>
      <div className="mt-1">{children}</div>
    </div>
  );
}
