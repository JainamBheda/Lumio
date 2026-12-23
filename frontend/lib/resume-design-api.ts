import { ApiError } from "./api-client.ts";
import { apiBaseUrl } from "./auth-api.ts";
import type { CvFormat } from "./tailored-cv-api.ts";

/** How the confirmed CV is printed. A design changes spacing and color, never a word. */
export const LAYOUTS = [
  { value: "CLASSIC", label: "Classic", hint: "Name on the left, a line under each heading" },
  { value: "CENTERED", label: "Centered", hint: "Name in the middle, headings on a tinted band" },
  { value: "COMPACT", label: "Compact", hint: "Smaller text and margins, to fit more on a page" },
] as const;
/** `color` matches CvLook.Accent on the server: these are colors of the printed CV, not of the app. */
export const ACCENTS = [
  { value: "BLACK", label: "Black", color: "#000000" },
  { value: "BLUE", label: "Blue", color: "#1f4e79" },
  { value: "GREEN", label: "Green", color: "#1e5b3a" },
  { value: "MAROON", label: "Maroon", color: "#7a1f2b" },
] as const;

export type CvLook = { layout: typeof LAYOUTS[number]["value"]; accent: typeof ACCENTS[number]["value"] };
export const DEFAULT_LOOK: CvLook = { layout: "CLASSIC", accent: "BLACK" };

/** The look kept in this browser, or the default when there is none or it isn't one we know. */
export function parseLook(stored: string | null): CvLook {
  const [layout, accent] = (stored ?? "").split(":");
  return {
    layout: LAYOUTS.find((option) => option.value === layout)?.value ?? DEFAULT_LOOK.layout,
    accent: ACCENTS.find((option) => option.value === accent)?.value ?? DEFAULT_LOOK.accent,
  };
}
export const lookKey = (look: CvLook) => `${look.layout}:${look.accent}`;

export async function downloadDesignedCv(look: CvLook, format: CvFormat): Promise<Blob> {
  const query = new URLSearchParams({ format, layout: look.layout, accent: look.accent });
  const response = await fetch(`${apiBaseUrl()}/api/v1/resume/me/designed/file?${query}`, { credentials: "include", cache: "no-store" });
  if (!response.ok) {
    const problem = await response.json().catch(() => ({})) as { detail?: string; code?: string };
    throw new ApiError(response.status === 401 ? "Sign in to continue." : problem.detail ?? "The file could not be made.", response.status, problem.code ?? null);
  }
  return response.blob();
}

/** "Asha Rao - CV.pdf": built here too, as a browser can't read the server's name for it from another origin. */
export function designedCvFilename(fullName: string | null | undefined, format: CvFormat): string {
  const name = (fullName ?? "").replace(/[^\p{L}\p{M}\p{N} .,&+()-]+/gu, " ").replace(/\s+/g, " ").trim().slice(0, 60).trim();
  return `${name ? `${name} - ` : ""}CV.${format.toLowerCase()}`;
}
