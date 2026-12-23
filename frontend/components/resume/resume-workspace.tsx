"use client";

import { useEffect, useReducer, useRef, useState, useSyncExternalStore, type RefObject } from "react";
import { useRouter } from "next/navigation";
import { toast } from "sonner";
import { AlertCircle, ChevronDown, Download, FileText, LoaderCircle, Palette, PanelRight, Sparkles, Trash2, Upload } from "lucide-react";

import { useProfileChecked } from "@/components/app/profile-onboarding-gate";
import { MatchProfileEditor } from "@/components/profile/match-profile-editor";
import { ResumeEnhanceSheet } from "@/components/resume/resume-enhance-sheet";
import { ResumePreview, type PreviewKind } from "@/components/resume/resume-preview";
import { ResumeReadiness } from "@/components/resume/resume-readiness";
import { ResumeSectionCard, SECTIONS } from "@/components/resume/resume-section-card";
import { Alert, AlertDescription, AlertTitle } from "@/components/ui/alert";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent } from "@/components/ui/card";
import {
  DropdownMenu, DropdownMenuContent, DropdownMenuItem, DropdownMenuLabel, DropdownMenuRadioGroup, DropdownMenuRadioItem, DropdownMenuSeparator, DropdownMenuTrigger,
} from "@/components/ui/dropdown-menu";
import { Skeleton } from "@/components/ui/skeleton";
import { deleteResume, downloadResume, getCurrentResume, uploadResume, type ResumeMetadata } from "@/lib/resume-api";
import { ACCENTS, designedCvFilename, downloadDesignedCv, LAYOUTS, lookKey, parseLook, type CvLook } from "@/lib/resume-design-api";
import {
  confirmResumeReview, correctResumeReview, saveResumeReview, startResumeExtraction, withoutBlankItems,
  type ResumeExtraction, type ResumeSuggestion, type ReviewData,
} from "@/lib/resume-extraction-api";
import { INITIAL_RESUME_MANAGER_STATE, resumeManagerReducer } from "@/lib/resume-manager-state";
import { formatFileSize, MAX_RESUME_FILE_SIZE, validateResumeFile } from "@/lib/resume-upload";
import { applySuggestions, shown, type SectionKey } from "@/lib/resume-workspace";
import type { CvFormat } from "@/lib/tailored-cv-api";

const LOOK_KEY = "pentalamp:cv-look";
const messageOf = (problem: unknown) => problem instanceof Error ? problem.message : "We couldn't complete that request. Please try again.";
const signedOut = (problem: unknown) => problem instanceof Error && "status" in problem && problem.status === 401;

function subscribeWide(notify: () => void) {
  const query = window.matchMedia("(min-width: 64rem)");
  query.addEventListener("change", notify);
  return () => query.removeEventListener("change", notify);
}

function saveFile(file: Blob, name: string) {
  const url = URL.createObjectURL(file);
  const link = document.createElement("a");
  link.href = url;
  link.download = name;
  link.click();
  window.setTimeout(() => URL.revokeObjectURL(url), 30_000);
}

/** The resume page: the file and its tools on top, what was read from it on the left, and how it looks on the right. */
export function ResumeWorkspace() {
  const router = useRouter();
  const inputRef = useRef<HTMLInputElement>(null);
  const checked = useProfileChecked();
  const [state, dispatch] = useReducer(resumeManagerReducer, INITIAL_RESUME_MANAGER_STATE);
  const [fileError, setFileError] = useState("");
  const [extraction, setExtraction] = useState<{ file: string; result?: ResumeExtraction; error?: string } | null>(null);
  const [attempt, setAttempt] = useState(0);
  const [editing, setEditing] = useState<ReadonlySet<SectionKey>>(new Set());
  const [saving, setSaving] = useState(false);
  const [enhancing, setEnhancing] = useState(false);
  const [downloading, setDownloading] = useState(false);
  const [kind, setKind] = useState<PreviewKind>("original");
  // Null until the person chooses: open beside the cards on a wide screen, closed above them on a narrow one.
  const [previewChoice, setPreviewChoice] = useState<boolean | null>(null);
  const wide = useSyncExternalStore(subscribeWide, () => window.matchMedia("(min-width: 64rem)").matches, () => false);
  // Nothing that uses the look is drawn before the resume has loaded, so the server never renders it.
  const [look, setLook] = useState<CvLook>(() => {
    try { return parseLook(typeof window === "undefined" ? null : window.localStorage.getItem(LOOK_KEY)); } catch { return parseLook(null); }
  });

  const resume = state.resume;
  const fileKey = resume ? `${resume.id}:${resume.updatedAt}` : null;
  const previewOpen = previewChoice ?? wide;

  useEffect(() => {
    let active = true;
    getCurrentResume()
      .then((loaded) => { if (active) dispatch({ type: "loaded", resume: loaded }); })
      .catch((problem: unknown) => {
        if (!active) return;
        if (signedOut(problem)) router.replace("/login");
        else dispatch({ type: "load-failed", error: messageOf(problem) });
      });
    return () => { active = false; };
  }, [router]);

  useEffect(() => {
    // Starting an extraction is a write: wait until the profile check lets this page through.
    if (!checked || !fileKey) return;
    let active = true;
    startResumeExtraction()
      .then((result) => { if (active) setExtraction({ file: fileKey, result }); })
      .catch((problem: unknown) => {
        if (!active) return;
        if (signedOut(problem)) router.replace("/login");
        else setExtraction({ file: fileKey, error: messageOf(problem) });
      });
    return () => { active = false; };
  }, [attempt, checked, fileKey, router]);

  // An answer about a file that has since been replaced is not shown.
  const read = extraction && extraction.file === fileKey ? extraction : null;
  const result = read?.result ?? null;
  const review = result?.reviewData ?? null;
  const confirmed = result?.reviewStatus === "CONFIRMED";
  const version = confirmed ? result.updatedAt : null;
  const working = saving || state.uploading || state.deleting;

  /** A valid file is uploaded straight away; there is no separate submit step. */
  async function chooseFile(file: File | undefined) {
    if (inputRef.current) inputRef.current.value = "";
    if (!file || working) return;
    const refused = validateResumeFile(file);
    setFileError(refused ?? "");
    dispatch({ type: "clear-error" });
    if (refused) return;
    if (editing.size && !window.confirm("Replace the file and lose the changes you haven't saved?")) return;
    const replacing = Boolean(resume);
    dispatch({ type: "upload-started" });
    try {
      const saved = await uploadResume(file, replacing, (progress) => dispatch({ type: "upload-progress", progress }));
      setEditing(new Set());
      setKind("original");
      dispatch({ type: "upload-complete", resume: saved });
      toast.success(replacing ? "Resume replaced" : "Resume uploaded");
    } catch (problem) {
      dispatch({ type: "upload-failed", error: messageOf(problem) });
      if (signedOut(problem)) router.replace("/login");
    }
  }

  async function confirmDelete() {
    dispatch({ type: "delete-started" });
    try {
      await deleteResume();
      setEditing(new Set());
      dispatch({ type: "delete-complete" });
      toast.success("Resume deleted");
    } catch (problem) {
      dispatch({ type: "delete-failed", error: messageOf(problem) });
      if (signedOut(problem)) router.replace("/login");
    }
  }

  /** Runs one change to the details. Resolves to a message when it failed. */
  async function change(action: () => Promise<ResumeExtraction>): Promise<string | null> {
    if (!fileKey) return null;
    setSaving(true);
    try {
      setExtraction({ file: fileKey, result: await action() });
      return null;
    } catch (problem) {
      if (signedOut(problem)) router.replace("/login");
      return messageOf(problem);
    } finally {
      setSaving(false);
    }
  }
  // Details already confirmed stay confirmed: the candidate typed this correction and pressed Save.
  const store = (next: ReviewData) => change(() => (confirmed ? correctResumeReview : saveResumeReview)(withoutBlankItems(next)));

  const edit = (key: SectionKey, open: boolean) => setEditing((all) => {
    const next = new Set(all);
    if (open) next.add(key); else next.delete(key);
    return next;
  });

  async function saveSection(key: SectionKey, patch: Partial<ReviewData>): Promise<string | null> {
    if (!review) return null;
    const failure = await store({ ...review, ...patch, identity: { ...review.identity, ...patch.identity } });
    if (failure) return failure;
    edit(key, false);
    toast.success(confirmed ? "Saved. Matches now use this." : "Saved");
    return null;
  }

  async function confirm() {
    const failure = await change(confirmResumeReview);
    if (failure) { toast.error(failure); return; }
    toast.success("Resume details confirmed");
  }

  async function applyEnhancements(accepted: ResumeSuggestion[]): Promise<string | null> {
    if (!review) return null;
    const { review: next, applied } = applySuggestions(review, accepted);
    const failure = await store(next);
    if (failure) return failure;
    setEnhancing(false);
    if (confirmed) setKind("designed");
    toast.success(`${applied} ${applied === 1 ? "change" : "changes"} applied`);
    return null;
  }

  function chooseLook(next: CvLook) {
    setLook(next);
    setKind("designed");
    setPreviewChoice(true);
    try { window.localStorage.setItem(LOOK_KEY, lookKey(next)); } catch { /* the choice lasts for this visit */ }
  }

  async function download(format: CvFormat | "ORIGINAL") {
    setDownloading(true);
    try {
      if (format === "ORIGINAL") saveFile(await downloadResume(), resume?.originalFilename ?? "resume");
      else saveFile(await downloadDesignedCv(look, format), designedCvFilename(shown(review?.identity.fullName), format));
    } catch (problem) {
      if (signedOut(problem)) router.replace("/login");
      toast.error(messageOf(problem));
    } finally {
      setDownloading(false);
    }
  }

  const header = (
    <div className="space-y-1">
      <h1 className="text-2xl font-semibold tracking-tight sm:text-3xl">Resume</h1>
      <p className="text-sm text-muted-foreground">What Pentalamp reads for every match and every application. Private to your account.</p>
    </div>
  );
  const picker = (
    <input ref={inputRef} type="file" className="sr-only" tabIndex={-1} aria-label="Choose a PDF or DOCX resume" disabled={working}
      accept=".pdf,.docx,application/pdf,application/vnd.openxmlformats-officedocument.wordprocessingml.document"
      onChange={(event) => void chooseFile(event.currentTarget.files?.item(0) ?? undefined)} />
  );
  const problems = (
    <>
      {state.error ? (
        <Alert variant="destructive"><AlertCircle aria-hidden="true" /><AlertTitle>We couldn&apos;t complete that request</AlertTitle><AlertDescription>{state.error}</AlertDescription></Alert>
      ) : null}
      {fileError ? <p role="alert" className="text-sm font-medium text-destructive">{fileError}</p> : null}
      {state.uploading ? <UploadProgress progress={state.progress} /> : null}
    </>
  );

  if (state.loading) {
    return (
      <div className="space-y-6" aria-busy="true">
        {header}
        <Skeleton className="h-16" role="status" aria-label="Loading your resume" />
        <div className="grid gap-6 lg:grid-cols-2"><div className="space-y-4"><Skeleton className="h-52" /><Skeleton className="h-32" /></div><Skeleton className="hidden h-96 lg:block" /></div>
      </div>
    );
  }

  if (!resume) {
    return (
      <div className="space-y-6">
        {header}
        {picker}
        {problems}
        <EmptyUpload disabled={working} inputRef={inputRef} onFile={(file) => void chooseFile(file)} />
      </div>
    );
  }

  return (
    <div className="space-y-6">
      {header}
      {picker}
      <div className="flex flex-wrap items-center gap-2 rounded-xl border bg-card p-3">
        <FileChip resume={resume} />
        <div className="flex flex-wrap items-center gap-2 xl:ml-auto">
          <Button type="button" disabled={!review || working || editing.size > 0} title={editing.size ? "Save or cancel your edits first" : undefined}
            onClick={() => setEnhancing(true)}><Sparkles aria-hidden="true" />Enhance</Button>
          <Button type="button" variant="outline" disabled={working} onClick={() => inputRef.current?.click()}><Upload aria-hidden="true" />Replace file</Button>
          <Button type="button" variant={previewOpen ? "secondary" : "outline"} aria-pressed={previewOpen} onClick={() => setPreviewChoice(!previewOpen)}>
            <PanelRight aria-hidden="true" />Preview
          </Button>
          <DesignMenu look={look} onLook={chooseLook} />
          <DropdownMenu>
            <DropdownMenuTrigger asChild>
              <Button type="button" variant="outline" disabled={downloading}>
                {downloading ? <LoaderCircle className="animate-spin" aria-hidden="true" /> : <Download aria-hidden="true" />}Download<ChevronDown aria-hidden="true" />
              </Button>
            </DropdownMenuTrigger>
            <DropdownMenuContent align="end" className="w-64">
              <DropdownMenuItem onSelect={() => void download("ORIGINAL")}>Original file ({resume.fileExtension.toUpperCase()})</DropdownMenuItem>
              <DropdownMenuItem disabled={!confirmed} onSelect={() => void download("PDF")}>Designed PDF</DropdownMenuItem>
              <DropdownMenuItem disabled={!confirmed} onSelect={() => void download("DOCX")}>Designed Word file</DropdownMenuItem>
              {confirmed ? null : <DropdownMenuLabel className="text-xs font-normal text-muted-foreground">Confirm your details to download the designed version.</DropdownMenuLabel>}
            </DropdownMenuContent>
          </DropdownMenu>
          <Button type="button" variant="ghost" size="icon" aria-label="Delete resume" disabled={working} onClick={() => dispatch({ type: "delete-prompt", open: true })}>
            <Trash2 aria-hidden="true" />
          </Button>
        </div>
      </div>

      {state.confirmDelete ? (
        <div className="rounded-lg border border-destructive/30 bg-destructive/5 p-4" role="group" aria-label="Confirm resume deletion">
          <p className="font-medium">Delete this resume?</p>
          <p className="mt-1 text-sm text-muted-foreground">This removes the file and what was read from it. Details you confirmed stay in your profile.</p>
          <div className="mt-4 flex gap-2">
            <Button type="button" variant="destructive" onClick={() => void confirmDelete()} disabled={state.deleting}>{state.deleting ? "Deleting…" : "Delete resume"}</Button>
            <Button type="button" variant="outline" autoFocus onClick={() => dispatch({ type: "delete-prompt", open: false })} disabled={state.deleting}>Keep resume</Button>
          </div>
        </div>
      ) : null}
      {problems}

      <div className={previewOpen ? "grid items-start gap-6 lg:grid-cols-2" : "mx-auto max-w-4xl"}>
        {previewOpen ? (
          <div className="min-w-0 lg:sticky lg:top-20 lg:order-2">
            <ResumePreview resume={resume} kind={kind} look={look} version={version} onKind={setKind} />
          </div>
        ) : null}
        <div className="min-w-0 space-y-4">
          {read?.error ? (
            <Alert variant="destructive">
              <AlertCircle aria-hidden="true" /><AlertTitle>We couldn&apos;t load your details</AlertTitle>
              <AlertDescription>{read.error}<Button type="button" variant="outline" size="sm" className="mt-2" onClick={() => { setExtraction(null); setAttempt(attempt + 1); }}>Try again</Button></AlertDescription>
            </Alert>
          ) : !result || !review ? (
            <div className="space-y-4" role="status" aria-label="Reading your resume"><Skeleton className="h-52" /><Skeleton className="h-32" /><Skeleton className="h-64" /></div>
          ) : (
            <>
              {result.extractionStatus !== "COMPLETED" ? (
                <Alert><AlertCircle aria-hidden="true" /><AlertTitle>We couldn&apos;t read the text in this file</AlertTitle>
                  <AlertDescription>It may be a scan or a picture. Fill in the cards below, or replace it with a PDF exported from Word or Google Docs.</AlertDescription></Alert>
              ) : null}
              {confirmed ? (
                <p className="text-sm text-muted-foreground"><span className="font-medium text-foreground">Details confirmed.</span> Matches and emails use what you see here.</p>
              ) : (
                <div className="flex flex-col gap-3 rounded-xl border border-amber bg-amber/15 p-4 sm:flex-row sm:items-center">
                  <div className="flex-1 text-sm">
                    <p className="font-medium">Check what we read, then confirm it</p>
                    <p className="text-muted-foreground">{editing.size ? "Save or cancel your edits first." : "Fix anything that’s wrong with the pencil. Matches use only what you confirm."}</p>
                  </div>
                  <Button type="button" disabled={working || editing.size > 0} onClick={() => void confirm()}>Confirm details</Button>
                </div>
              )}
              {SECTIONS.map((section) => (
                <ResumeSectionCard key={`${fileKey}:${section.key}`} section={section} review={review} extracted={result.extractedData} editing={editing.has(section.key)} busy={working}
                  onEdit={(open) => edit(section.key, open)} onSave={(patch) => saveSection(section.key, patch)} />
              ))}
            </>
          )}
        </div>
      </div>

      {enhancing && review ? <ResumeEnhanceSheet review={review} busy={saving} onApply={applyEnhancements} onClose={() => setEnhancing(false)} /> : null}

      {/* Both are worked out from the confirmed details, so they load again when those change. */}
      <div key={version ?? "unconfirmed"} className="mx-auto w-full max-w-4xl space-y-6">
        <MatchProfileEditor />
        <ResumeReadiness />
      </div>
    </div>
  );
}

function FileChip({ resume }: { resume: ResumeMetadata }) {
  return (
    <div className="flex min-w-0 items-center gap-3 px-1">
      <FileText className="size-5 shrink-0" aria-hidden="true" />
      <div className="min-w-0">
        <div className="flex min-w-0 flex-wrap items-center gap-x-2">
          <p className="max-w-56 truncate text-sm font-medium" title={resume.originalFilename}>{resume.originalFilename}</p>
          <Badge className="bg-amber text-black">Used for emails</Badge>
        </div>
        <p className="text-xs text-muted-foreground">
          {resume.fileExtension.toUpperCase()} · {formatFileSize(resume.fileSize)} · {new Intl.DateTimeFormat(undefined, { dateStyle: "medium" }).format(new Date(resume.updatedAt))}
          {resume.malwareScanStatus === "CLEAN" ? " · Security scan complete" : " · Not scanned for malware"}
        </p>
      </div>
    </div>
  );
}

function DesignMenu({ look, onLook }: { look: CvLook; onLook: (look: CvLook) => void }) {
  return (
    <DropdownMenu>
      <DropdownMenuTrigger asChild>
        <Button type="button" variant="outline"><Palette aria-hidden="true" />Design<ChevronDown aria-hidden="true" /></Button>
      </DropdownMenuTrigger>
      <DropdownMenuContent align="end" className="w-72">
        <DropdownMenuLabel>Layout</DropdownMenuLabel>
        <DropdownMenuRadioGroup value={look.layout} onValueChange={(value) => onLook({ ...look, layout: value as CvLook["layout"] })}>
          {LAYOUTS.map((option) => (
            <DropdownMenuRadioItem key={option.value} value={option.value}>
              <span><span className="block">{option.label}</span><span className="block text-xs text-muted-foreground">{option.hint}</span></span>
            </DropdownMenuRadioItem>
          ))}
        </DropdownMenuRadioGroup>
        <DropdownMenuSeparator />
        <DropdownMenuLabel>Heading color</DropdownMenuLabel>
        <DropdownMenuRadioGroup value={look.accent} onValueChange={(value) => onLook({ ...look, accent: value as CvLook["accent"] })}>
          {ACCENTS.map((option) => (
            <DropdownMenuRadioItem key={option.value} value={option.value}>
              <span className="size-3.5 rounded-full border" style={{ backgroundColor: option.color }} aria-hidden="true" />{option.label}
            </DropdownMenuRadioItem>
          ))}
        </DropdownMenuRadioGroup>
      </DropdownMenuContent>
    </DropdownMenu>
  );
}

function UploadProgress({ progress }: { progress: number }) {
  return (
    <div className="space-y-2 rounded-lg border bg-card p-4">
      <div className="flex justify-between text-xs text-muted-foreground"><span>Uploading securely. Keep this page open.</span><span>{progress}%</span></div>
      <div className="h-2 overflow-hidden rounded-full bg-muted" role="progressbar" aria-label="Resume upload progress" aria-valuemin={0} aria-valuemax={100} aria-valuenow={progress}>
        <div className="h-full rounded-full bg-primary transition-[width]" style={{ width: `${progress}%` }} />
      </div>
    </div>
  );
}

function EmptyUpload({ disabled, inputRef, onFile }: { disabled: boolean; inputRef: RefObject<HTMLInputElement | null>; onFile: (file: File | undefined) => void }) {
  return (
    <Card>
      <CardContent className="py-4">
        <div className="rounded-xl border border-dashed bg-muted/30 px-5 py-12 text-center" onDragOver={(event) => event.preventDefault()}
          onDrop={(event) => { event.preventDefault(); onFile(event.dataTransfer.files.item(0) ?? undefined); }}>
          <div className="mx-auto mb-3 flex size-11 items-center justify-center rounded-xl bg-pumpkin/20"><Upload className="size-5" aria-hidden="true" /></div>
          <h2 className="font-medium">Start with your latest resume</h2>
          <p className="mx-auto mt-1 max-w-md text-sm text-muted-foreground">
            Drop a PDF or Word file here, or choose one. We read it into cards you can check and correct. Up to {formatFileSize(MAX_RESUME_FILE_SIZE)}.
          </p>
          <Button type="button" className="mt-5" disabled={disabled} onClick={() => inputRef.current?.click()}><Upload aria-hidden="true" />Choose a file</Button>
        </div>
      </CardContent>
    </Card>
  );
}
