"use client";

import { useRef, useState } from "react";
import { useRouter } from "next/navigation";
import { FileText, LoaderCircle, Upload } from "lucide-react";

import { Button } from "@/components/ui/button";
import { getCurrentResume, ResumeApiError, uploadResume } from "@/lib/resume-api";
import { startResumeExtraction, type ReviewData } from "@/lib/resume-extraction-api";
import { formatFileSize, MAX_RESUME_FILE_SIZE, validateResumeFile } from "@/lib/resume-upload";

type Notice = { tone: "info" | "error"; text: string };

/** Uploads a resume as soon as it is chosen and hands its details to the form. */
export function ResumeAutofill({
  onBusyChange,
  onDetails,
}: {
  onBusyChange: (busy: boolean) => void;
  /** Applies the details and returns the labels of the fields it filled. */
  onDetails: (review: ReviewData) => string[];
}) {
  const router = useRouter();
  const inputRef = useRef<HTMLInputElement>(null);
  const [status, setStatus] = useState<string | null>(null);
  const [notice, setNotice] = useState<Notice | null>(null);
  const busy = status !== null;

  async function importFile(file: File | undefined) {
    if (inputRef.current) inputRef.current.value = "";
    if (!file || busy) return;
    const invalid = validateResumeFile(file);
    if (invalid) {
      setNotice({ tone: "error", text: invalid });
      return;
    }
    setNotice(null);
    setStatus("Uploading securely…");
    onBusyChange(true);
    try {
      const current = await getCurrentResume();
      const resume = await uploadResume(file, current !== null, (percent) => {
        setStatus(percent < 100 ? `Uploading securely… ${percent}%` : "Reading your resume…");
      });
      if (resume.extractionStatus !== "COMPLETED") {
        setNotice({ tone: "info", text: "Your resume is saved, but we couldn't read its text. Fill in the fields below." });
        return;
      }
      setStatus("Reading your resume…");
      const extraction = await startResumeExtraction();
      const filled = onDetails(extraction.reviewData);
      setNotice({
        tone: "info",
        text: filled.length
          ? `Filled from your resume: ${filled.join(", ")}. Check each value, then continue. You can review experience, projects and skills on the Resume page after finishing.`
          : "Your resume is saved. We found nothing new for the empty fields below.",
      });
    } catch (error: unknown) {
      if (error instanceof ResumeApiError && error.status === 401) {
        router.replace("/login");
        return;
      }
      setNotice({
        tone: "error",
        text: error instanceof ResumeApiError ? error.message : "We couldn't read that resume. Try again or fill in the fields below.",
      });
    } finally {
      setStatus(null);
      onBusyChange(false);
    }
  }

  return (
    <div
      className="rounded-xl border border-dashed border-primary/40 bg-primary/5 p-4"
      onDragOver={(event) => event.preventDefault()}
      onDrop={(event) => { event.preventDefault(); void importFile(event.dataTransfer.files.item(0) ?? undefined); }}
    >
      <div className="flex flex-col gap-3 sm:flex-row sm:items-center">
        <FileText className="size-6 shrink-0 text-foreground" aria-hidden="true" />
        <div className="min-w-0 flex-1">
          <p className="text-sm font-medium">Fill this in from your resume</p>
          <p className="text-xs text-muted-foreground">
            PDF or DOCX, up to {formatFileSize(MAX_RESUME_FILE_SIZE)}. It uploads as soon as you choose it and stays private.
          </p>
        </div>
        <input ref={inputRef} className="sr-only" type="file" tabIndex={-1} disabled={busy}
          accept=".pdf,.docx,application/pdf,application/vnd.openxmlformats-officedocument.wordprocessingml.document"
          aria-label="Choose a resume to fill your profile"
          onChange={(event) => void importFile(event.currentTarget.files?.item(0) ?? undefined)} />
        <Button type="button" variant="outline" disabled={busy} onClick={() => inputRef.current?.click()}>
          {busy ? <LoaderCircle className="animate-spin" aria-hidden="true" /> : <Upload aria-hidden="true" />}
          Upload resume
        </Button>
      </div>
      <p role="status" className="mt-2 text-sm text-muted-foreground empty:hidden">
        {status ?? (notice?.tone === "info" ? notice.text : null)}
      </p>
      {notice?.tone === "error" && !busy ? <p role="alert" className="mt-2 text-sm text-destructive">{notice.text}</p> : null}
    </div>
  );
}
