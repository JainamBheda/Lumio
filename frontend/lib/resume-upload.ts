export const PDF_MIME_TYPE = "application/pdf";
export const DOCX_MIME_TYPE =
  "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
export const DEFAULT_RESUME_MAX_BYTES = 10 * 1024 * 1024;

const configuredMaxBytes = Number(process.env.NEXT_PUBLIC_RESUME_MAX_FILE_SIZE);

export const MAX_RESUME_FILE_SIZE =
  Number.isFinite(configuredMaxBytes) && configuredMaxBytes > 0
    ? Math.min(configuredMaxBytes, 100 * 1024 * 1024)
    : DEFAULT_RESUME_MAX_BYTES;

export type ResumeFileLike = Pick<File, "name" | "type" | "size">;

export function validateResumeFile(
  file: ResumeFileLike,
  maxBytes = MAX_RESUME_FILE_SIZE,
): string | undefined {
  if (file.size <= 0) return "Choose a file that is not empty.";
  if (file.size > maxBytes) {
    return `Choose a file smaller than ${formatFileSize(maxBytes)}.`;
  }

  const extension = file.name.split(".").at(-1)?.toLowerCase();
  const acceptedMime =
    (extension === "pdf" && file.type === PDF_MIME_TYPE) ||
    (extension === "docx" && file.type === DOCX_MIME_TYPE);
  if (!acceptedMime) return "Choose a PDF or DOCX file with a matching file type.";
  return undefined;
}

export function formatFileSize(bytes: number): string {
  if (bytes < 1024) return `${bytes} B`;
  const units = ["KB", "MB", "GB"];
  let value = bytes / 1024;
  let unit = 0;
  while (value >= 1024 && unit < units.length - 1) {
    value /= 1024;
    unit += 1;
  }
  return `${value.toFixed(value >= 10 || Number.isInteger(value) ? 0 : 1)} ${units[unit]}`;
}
