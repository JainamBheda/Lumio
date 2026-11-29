"use client";

import { useEffect, useReducer, useRef, useState, type RefObject } from "react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { toast } from "sonner";
import {
  AlertCircle,
  Check,
  Download,
  FileText,
  LoaderCircle,
  ShieldCheck,
  Trash2,
  Upload,
} from "lucide-react";

import { Alert, AlertDescription, AlertTitle } from "@/components/ui/alert";
import { Button } from "@/components/ui/button";
import {
  Card,
  CardContent,
  CardDescription,
  CardHeader,
  CardTitle,
} from "@/components/ui/card";
import {
  deleteResume,
  downloadResume,
  getCurrentResume,
  ResumeApiError,
  type ResumeMetadata,
  uploadResume,
} from "@/lib/resume-api";
import {
  formatFileSize,
  MAX_RESUME_FILE_SIZE,
  validateResumeFile,
} from "@/lib/resume-upload";
import {
  INITIAL_RESUME_MANAGER_STATE,
  resumeManagerReducer,
} from "@/lib/resume-manager-state";

function displayDate(value: string): string {
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return "Recently updated";
  return new Intl.DateTimeFormat(undefined, {
    dateStyle: "medium",
    timeStyle: "short",
  }).format(date);
}

function safeError(error: unknown): string {
  if (error instanceof ResumeApiError) return error.message;
  return "We couldn't complete that resume request. Please try again.";
}

function extractionMessage(status: ResumeMetadata["extractionStatus"]): string {
  switch (status) {
    case "PENDING": return "Resume uploaded; text extraction is queued.";
    case "PROCESSING": return "Resume text is being processed.";
    case "COMPLETED": return "Resume processing completed.";
    case "NEEDS_OCR": return "This resume appears scanned and needs OCR before its text can be read.";
    case "MANUAL_REVIEW": return "Resume uploaded, but its text needs manual review.";
    case "FAILED": return "Resume uploaded, but text processing failed. You can still download the file.";
  }
}

export function ResumeManager() {
  const router = useRouter();
  const inputRef = useRef<HTMLInputElement>(null);
  const [state, dispatch] = useReducer(
    resumeManagerReducer,
    INITIAL_RESUME_MANAGER_STATE,
  );
  const [selectedFile, setSelectedFile] = useState<File | null>(null);
  const [fileError, setFileError] = useState<string | null>(null);

  useEffect(() => {
    let active = true;
    getCurrentResume()
      .then((resume) => {
        if (active) dispatch({ type: "loaded", resume });
      })
      .catch((error: unknown) => {
        if (!active) return;
        if (error instanceof ResumeApiError && error.status === 401) {
          router.replace("/login");
          return;
        }
        dispatch({ type: "load-failed", error: safeError(error) });
      });
    return () => {
      active = false;
    };
  }, [router]);

  function chooseFile(file: File | undefined) {
    if (!file) return;
    const validationError = validateResumeFile(file);
    setFileError(validationError ?? null);
    setSelectedFile(validationError ? null : file);
    if (validationError && inputRef.current) inputRef.current.value = "";
    dispatch({ type: "clear-error" });
  }

  async function uploadSelected() {
    if (!selectedFile) return;
    dispatch({ type: "upload-started" });
    try {
      const resume = await uploadResume(selectedFile, Boolean(state.resume), (progress) => {
        dispatch({ type: "upload-progress", progress });
      });
      dispatch({ type: "upload-complete", resume });
      setSelectedFile(null);
      setFileError(null);
      if (inputRef.current) inputRef.current.value = "";
      toast.success(state.resume ? "Resume replaced" : "Resume uploaded");
    } catch (error: unknown) {
      const message = safeError(error);
      dispatch({ type: "upload-failed", error: message });
      if (error instanceof ResumeApiError && error.status === 401) router.replace("/login");
    }
  }

  async function download() {
    try {
      const blob = await downloadResume();
      const objectUrl = URL.createObjectURL(blob);
      const anchor = document.createElement("a");
      anchor.href = objectUrl;
      anchor.download = state.resume?.originalFilename ?? "resume";
      anchor.click();
      window.setTimeout(() => URL.revokeObjectURL(objectUrl), 30_000);
    } catch (error: unknown) {
      dispatch({ type: "load-failed", error: safeError(error) });
      if (error instanceof ResumeApiError && error.status === 401) router.replace("/login");
    }
  }

  async function confirmDelete() {
    dispatch({ type: "delete-started" });
    try {
      await deleteResume();
      dispatch({ type: "delete-complete" });
      toast.success("Resume deleted");
    } catch (error: unknown) {
      dispatch({ type: "delete-failed", error: safeError(error) });
      if (error instanceof ResumeApiError && error.status === 401) router.replace("/login");
    }
  }

  if (state.loading) {
    return (
      <Card aria-busy="true">
        <CardContent className="flex items-center gap-3 py-8 text-sm text-muted-foreground">
          <LoaderCircle className="size-4 animate-spin" aria-hidden="true" />
          Loading your resume…
        </CardContent>
      </Card>
    );
  }

  const resume = state.resume;

  return (
    <div className="mx-auto flex w-full max-w-4xl flex-col gap-6">
      <div className="space-y-2">
        <p className="text-sm font-medium text-primary">Your documents</p>
        <h1 className="text-3xl font-semibold tracking-tight text-foreground">Resume</h1>
        <p className="max-w-2xl text-sm leading-6 text-muted-foreground">
          Keep one current resume ready for your job search. Your file is private
          and can only be managed from your signed-in account.
        </p>
      </div>

      {state.error && (
        <Alert variant="destructive">
          <AlertCircle aria-hidden="true" />
          <AlertTitle>We couldn&apos;t complete that request</AlertTitle>
          <AlertDescription>{state.error}</AlertDescription>
        </Alert>
      )}

      <Card>
        <CardHeader className="border-b">
          <CardTitle>{resume ? "Current resume" : "Upload your resume"}</CardTitle>
          <CardDescription>
            PDF or DOCX · up to {formatFileSize(MAX_RESUME_FILE_SIZE)} · one active file
          </CardDescription>
        </CardHeader>
        <CardContent className="space-y-5 pt-5">
          {resume ? (
            <ResumeFileCard resume={resume} onDownload={download} />
          ) : (
            <div className="rounded-xl border border-dashed border-border bg-muted/30 px-5 py-8 text-center">
              <div className="mx-auto mb-3 flex size-11 items-center justify-center rounded-xl bg-primary/10 text-primary">
                <Upload className="size-5" aria-hidden="true" />
              </div>
              <h2 className="font-medium text-foreground">Start with your latest resume</h2>
              <p className="mt-1 text-sm text-muted-foreground">
                Choose a PDF or DOCX from your device, or drop it here.
              </p>
              <FilePicker
                inputRef={inputRef}
                disabled={state.uploading || state.deleting}
                onFile={chooseFile}
              />
            </div>
          )}

          {resume && (
            <div className="flex flex-wrap items-center gap-3 border-t pt-5">
              <Button type="button" variant="outline" asChild>
                <Link href="/resume/review">Review extracted details</Link>
              </Button>
              <FilePicker
                inputRef={inputRef}
                disabled={state.uploading || state.deleting}
                onFile={chooseFile}
                buttonLabel="Choose replacement"
                buttonVariant="outline"
              />
              <Button
                type="button"
                variant="ghost"
                disabled={state.uploading || state.deleting}
                onClick={() => dispatch({ type: "delete-prompt", open: true })}
              >
                <Trash2 aria-hidden="true" />
                Delete
              </Button>
            </div>
          )}

          {fileError && (
            <p role="alert" className="text-sm font-medium text-destructive">
              {fileError}
            </p>
          )}

          {selectedFile && (
            <div className="rounded-lg border bg-background p-4">
              <div className="flex min-w-0 items-center gap-3">
                <FileText className="size-5 shrink-0 text-primary" aria-hidden="true" />
                <div className="min-w-0 flex-1">
                  <p className="truncate text-sm font-medium text-foreground">{selectedFile.name}</p>
                  <p className="text-xs text-muted-foreground">{formatFileSize(selectedFile.size)}</p>
                </div>
                {!state.uploading && (
                  <Button type="button" variant="ghost" size="icon-sm" aria-label="Remove selected file"
                    onClick={() => { setSelectedFile(null); setFileError(null); }}>
                    <span aria-hidden="true">×</span>
                  </Button>
                )}
              </div>
              {state.uploading && (
                <div className="mt-4 space-y-2" aria-live="polite">
                  <div className="flex justify-between text-xs text-muted-foreground">
                    <span>Uploading securely</span><span>{state.progress}%</span>
                  </div>
                  <div className="h-2 overflow-hidden rounded-full bg-muted" role="progressbar"
                    aria-label="Resume upload progress" aria-valuemin={0} aria-valuemax={100}
                    aria-valuenow={state.progress}>
                    <div className="h-full rounded-full bg-primary transition-[width]" style={{ width: `${state.progress}%` }} />
                  </div>
                </div>
              )}
              <div className="mt-4 flex flex-wrap gap-2">
                <Button type="button" onClick={uploadSelected} disabled={state.uploading || state.deleting}>
                  {state.uploading ? <LoaderCircle className="animate-spin" aria-hidden="true" /> : <Upload aria-hidden="true" />}
                  {state.uploading ? "Uploading…" : resume ? "Replace resume" : "Upload resume"}
                </Button>
                {!state.uploading && (
                  <Button type="button" variant="outline" onClick={() => { setSelectedFile(null); setFileError(null); }}>
                    Cancel
                  </Button>
                )}
              </div>
            </div>
          )}

          {state.confirmDelete && resume && (
            <div className="rounded-lg border border-destructive/30 bg-destructive/5 p-4" role="group" aria-label="Confirm resume deletion">
              <p className="font-medium text-foreground">Delete this resume?</p>
              <p className="mt-1 text-sm text-muted-foreground">This removes the file from your account.</p>
              <div className="mt-4 flex gap-2">
                <Button type="button" variant="destructive" onClick={confirmDelete} disabled={state.deleting}>
                  {state.deleting ? <LoaderCircle className="animate-spin" aria-hidden="true" /> : <Trash2 aria-hidden="true" />}
                  {state.deleting ? "Deleting…" : "Delete resume"}
                </Button>
                <Button type="button" variant="outline" onClick={() => dispatch({ type: "delete-prompt", open: false })} disabled={state.deleting}>
                  Keep resume
                </Button>
              </div>
            </div>
          )}

          {state.uploading && (
            <p className="text-xs text-muted-foreground" aria-live="polite">
              Keep this page open until the upload finishes.
            </p>
          )}
        </CardContent>
      </Card>

      <Card size="sm" className="border-primary/15 bg-primary/[0.03]">
        <CardContent className="flex gap-3 py-4">
          <ShieldCheck className="mt-0.5 size-5 shrink-0 text-primary" aria-hidden="true" />
          <div className="space-y-1">
            <p className="text-sm font-medium text-foreground">Private file storage</p>
            <p className="text-sm leading-5 text-muted-foreground">
              Files are served through authenticated requests and are never shared with a public link.
              {resume?.malwareScanStatus === "NOT_CONFIGURED" &&
                " Malware scanning is not configured for this environment."}
            </p>
          </div>
        </CardContent>
      </Card>
    </div>
  );
}

function ResumeFileCard({
  resume,
  onDownload,
}: {
  resume: ResumeMetadata;
  onDownload: () => void;
}) {
  return (
    <div className="flex flex-col gap-4 rounded-xl border bg-background p-4 sm:flex-row sm:items-center">
      <div className="flex size-11 shrink-0 items-center justify-center rounded-xl bg-primary/10 text-primary">
        <FileText className="size-5" aria-hidden="true" />
      </div>
      <div className="min-w-0 flex-1">
        <p className="truncate font-medium text-foreground">{resume.originalFilename}</p>
        <p className="mt-1 text-sm text-muted-foreground">
          {resume.fileExtension.toUpperCase()} · {formatFileSize(resume.fileSize)}
        </p>
        <p className="mt-1 text-xs text-muted-foreground">Updated {displayDate(resume.updatedAt)}</p>
        <p className="mt-2 text-sm text-muted-foreground" role="status">
          {extractionMessage(resume.extractionStatus)}
        </p>
        {resume.malwareScanStatus === "CLEAN" && (
          <p className="mt-2 flex items-center gap-1.5 text-xs text-emerald-700 dark:text-emerald-400">
            <Check className="size-3.5" aria-hidden="true" /> Security scan complete
          </p>
        )}
      </div>
      <Button type="button" variant="outline" onClick={onDownload} className="sm:self-center">
        <Download aria-hidden="true" />
        Download
      </Button>
    </div>
  );
}

function FilePicker({
  inputRef,
  disabled,
  onFile,
  buttonLabel = "Browse files",
  buttonVariant = "outline",
}: {
      inputRef: RefObject<HTMLInputElement | null>;
  disabled: boolean;
  onFile: (file: File | undefined) => void;
  buttonLabel?: string;
  buttonVariant?: "outline" | "secondary";
}) {
  return (
    <div className="mt-5" onDragOver={(event) => event.preventDefault()}
      onDrop={(event) => { event.preventDefault(); onFile(event.dataTransfer.files.item(0) ?? undefined); }}>
      <input ref={inputRef} className="sr-only" type="file" accept=".pdf,.docx,application/pdf,application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        aria-label="Choose a PDF or DOCX resume" disabled={disabled}
        onChange={(event) => onFile(event.currentTarget.files?.item(0) ?? undefined)} />
      <Button type="button" variant={buttonVariant} disabled={disabled} onClick={() => inputRef.current?.click()}>
        <Upload aria-hidden="true" />{buttonLabel}
      </Button>
      <p className="mt-2 text-xs text-muted-foreground">Drag and drop a file here, or choose one from your device.</p>
    </div>
  );
}
