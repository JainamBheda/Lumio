import { getCsrfToken } from "./auth-api.ts";

const DEFAULT_BASE_URL = "http://localhost:8080";
const RESOURCE = "/api/v1/resume/me";

export type ResumeMetadata = {
  id: string;
  originalFilename: string;
  fileExtension: "pdf" | "docx";
  mimeType: string;
  fileSize: number;
  uploadStatus: "AVAILABLE";
  storageProvider: "local" | "s3";
  malwareScanStatus: "NOT_CONFIGURED" | "CLEAN";
  extractionStatus: "PENDING" | "PROCESSING" | "COMPLETED" | "NEEDS_OCR" | "MANUAL_REVIEW" | "FAILED";
  createdAt: string;
  updatedAt: string;
};

export class ResumeApiError extends Error {
  readonly status: number;
  readonly code: string;

  constructor(message: string, status: number, code: string) {
    super(message);
    this.name = "ResumeApiError";
    this.status = status;
    this.code = code;
  }
}

function apiUrl(): string {
  const base = (process.env.NEXT_PUBLIC_API_BASE_URL ?? DEFAULT_BASE_URL).replace(
    /\/+$/,
    "",
  );
  return `${base}${RESOURCE}`;
}

function safeMessage(code: unknown, status: number): string {
  if (code === "FILE_TOO_LARGE") return "That file is larger than the upload limit.";
  if (code === "INVALID_RESUME_FILE") return "Upload a valid PDF or DOCX file.";
  if (code === "RATE_LIMITED") return "Too many uploads. Please wait a little and try again.";
  if (code === "RESUME_ALREADY_EXISTS") return "A resume is already saved. Replace it instead.";
  if (code === "RESUME_UPLOAD_IN_PROGRESS") return "An upload is already running. Try again shortly.";
  if (code === "RESUME_NOT_FOUND") return "There is no saved resume to manage.";
  if (code === "RESUME_STORAGE_UNAVAILABLE") return "Resume storage is temporarily unavailable. Try again.";
  if (status === 401 || status === 403) return "Your session expired. Sign in again and retry.";
  return "We couldn't complete that resume request. Please try again.";
}

async function parseFailure(response: Response): Promise<ResumeApiError> {
  let code: unknown;
  try {
    const body: unknown = await response.json();
    if (typeof body === "object" && body !== null && "code" in body) {
      code = body.code;
    }
  } catch {
    // Use fixed, safe copy for non-JSON errors too.
  }
  return new ResumeApiError(
    safeMessage(code, response.status),
    response.status,
    typeof code === "string" ? code : "REQUEST_FAILED",
  );
}

export async function getCurrentResume(): Promise<ResumeMetadata | null> {
  const response = await fetch(apiUrl(), {
    credentials: "include",
    cache: "no-store",
  });
  if (response.status === 404) return null;
  if (!response.ok) throw await parseFailure(response);
  return (await response.json()) as ResumeMetadata;
}

export async function uploadResume(
  file: File,
  replace: boolean,
  onProgress: (percent: number) => void,
): Promise<ResumeMetadata> {
  let csrf: string;
  try {
    csrf = await getCsrfToken();
  } catch {
    throw new ResumeApiError(
      "Your session expired. Sign in again and retry.",
      401,
      "UNAUTHORIZED",
    );
  }

  return new Promise((resolve, reject) => {
    const request = new XMLHttpRequest();
    request.open(replace ? "PUT" : "POST", apiUrl());
    request.withCredentials = true;
    request.setRequestHeader("X-CSRF-TOKEN", csrf);
    request.upload.addEventListener("progress", (event) => {
      if (event.lengthComputable) {
        onProgress(Math.min(100, Math.round((event.loaded / event.total) * 100)));
      }
    });
    request.addEventListener("error", () => {
      reject(new ResumeApiError(
        "We couldn't reach resume storage. Check your connection and retry.",
        0,
        "NETWORK_ERROR",
      ));
    });
    request.addEventListener("abort", () => {
      reject(new ResumeApiError(
        "The upload was interrupted. You can try again.",
        0,
        "UPLOAD_INTERRUPTED",
      ));
    });
    request.addEventListener("load", () => {
      if (request.status < 200 || request.status >= 300) {
        let code: unknown;
        try {
          const body: unknown = JSON.parse(request.responseText);
          if (typeof body === "object" && body !== null && "code" in body) {
            code = body.code;
          }
        } catch {
          // Keep the fixed message for invalid or empty problem bodies.
        }
        reject(new ResumeApiError(
          safeMessage(code, request.status),
          request.status,
          typeof code === "string" ? code : "REQUEST_FAILED",
        ));
        return;
      }
      try {
        resolve(JSON.parse(request.responseText) as ResumeMetadata);
      } catch {
        reject(new ResumeApiError(
          "The server returned an unreadable response. Please retry.",
          request.status,
          "INVALID_RESPONSE",
        ));
      }
    });
    const body = new FormData();
    body.append("file", file, file.name);
    try {
      request.send(body);
    } catch {
      reject(new ResumeApiError("We couldn't start the upload. Please retry.", 0, "UPLOAD_FAILED"));
    }
  });
}

export async function downloadResume(): Promise<Blob> {
  const response = await fetch(`${apiUrl()}/download`, {
    credentials: "include",
    cache: "no-store",
  });
  if (!response.ok) throw await parseFailure(response);
  return response.blob();
}

export async function deleteResume(): Promise<void> {
  let csrf: string;
  try {
    csrf = await getCsrfToken();
  } catch {
    throw new ResumeApiError(
      "Your session expired. Sign in again and retry.",
      401,
      "UNAUTHORIZED",
    );
  }
  const response = await fetch(apiUrl(), {
    method: "DELETE",
    credentials: "include",
    cache: "no-store",
    headers: { "X-CSRF-TOKEN": csrf },
  });
  if (!response.ok) throw await parseFailure(response);
}

export const resumeApiUrl = apiUrl;
export const resumeApiSafeMessage = safeMessage;
