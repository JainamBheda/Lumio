import { api, ApiError } from "./api-client.ts";
import { apiBaseUrl } from "./auth-api.ts";

/**
 * The candidate's confirmed CV in the order that suits one listing. Nothing is written for them: `changes` says what
 * moved, and `missing` is what the listing asks for that their CV doesn't mention.
 */
export type CvEntry = { title: string; detail: string; dates: string; bullets: string[]; technologies: string[]; links: string[] };
export type CvSection = { heading: string; entries: CvEntry[]; lines: string[] };
export type TailoredCv = { fullName: string | null; contact: string[]; matched: string[]; missing: string[]; changes: string[] };
export type TailoredCvPreview = {
  confirmed: boolean; jobTitle: string; company: string; skillsKnown: boolean; cv: TailoredCv | null; sections: CvSection[];
};
export type CvFormat = "PDF" | "DOCX";

const path = (jobId: string, rest = "") => `/resume/me/tailored${rest}?jobId=${encodeURIComponent(jobId)}`;

export const previewTailoredCv = (jobId: string) => api<TailoredCvPreview>(path(jobId));

/** The file itself. Its name is built here too: a browser can't read the server's name for it from another origin. */
export async function downloadTailoredCv(jobId: string, format: CvFormat): Promise<Blob> {
  const response = await fetch(`${apiBaseUrl()}/api/v1${path(jobId, "/file")}&format=${format}`, { credentials: "include", cache: "no-store" });
  if (!response.ok) {
    const problem = await response.json().catch(() => ({})) as { detail?: string; code?: string };
    throw new ApiError(response.status === 401 ? "Sign in to continue." : problem.detail ?? "The file could not be made.", response.status, problem.code ?? null);
  }
  return response.blob();
}

/** "Asha Rao - Java Developer - Acme.pdf": letters and digits of any script, and nothing a file name can't hold. */
export function tailoredCvFilename(preview: TailoredCvPreview, format: CvFormat): string {
  const parts = [preview.cv?.fullName, preview.jobTitle, preview.company]
    .map((part) => (part ?? "").replace(/[^\p{L}\p{M}\p{N} .,&+()-]+/gu, " ").replace(/\s+/g, " ").trim().slice(0, 60).trim())
    .filter(Boolean);
  return `${parts.join(" - ") || "CV"}.${format.toLowerCase()}`;
}

/** What the candidate is told about the order when nothing had to move. */
export function unchangedText(preview: TailoredCvPreview): string | null {
  if (!preview.cv || preview.cv.changes.length) return null;
  return preview.skillsKnown
    ? "Your CV already suits this listing's order, so nothing moved."
    : "Pentalamp found no skills named in this listing, so your CV is in its usual order.";
}

export function missingText(missing: string[]): string | null {
  if (!missing.length) return null;
  const shown = missing.slice(0, 12).join(", ");
  return `The listing also asks for ${shown}${missing.length > 12 ? ` and ${missing.length - 12} more` : ""}. Your confirmed CV doesn't mention ${missing.length === 1 ? "it" : "them"}, so nothing was added. If you have used ${missing.length === 1 ? "it" : "one of them"}, add it to your CV.`;
}
