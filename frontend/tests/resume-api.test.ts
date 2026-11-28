import assert from "node:assert/strict";
import test from "node:test";

import { clearCsrfTokenCache } from "../lib/auth-api.ts";
import {
  getCurrentResume,
  resumeApiSafeMessage,
  resumeApiUrl,
  uploadResume,
} from "../lib/resume-api.ts";

const resume = {
  id: "resume-id",
  originalFilename: "resume.pdf",
  fileExtension: "pdf",
  mimeType: "application/pdf",
  fileSize: 100,
  uploadStatus: "AVAILABLE",
  storageProvider: "local",
  malwareScanStatus: "NOT_CONFIGURED",
  extractionStatus: "COMPLETED",
  createdAt: "2026-11-27T00:00:00Z",
  updatedAt: "2026-11-27T00:00:00Z",
};

class FakeUploadTarget {
  private listeners = new Map<string, Array<(event: { lengthComputable?: boolean; loaded?: number; total?: number }) => void>>();
  addEventListener(type: string, callback: (event: { lengthComputable?: boolean; loaded?: number; total?: number }) => void) {
    const values = this.listeners.get(type) ?? [];
    values.push(callback);
    this.listeners.set(type, values);
  }
  emit(type: string, event: { lengthComputable?: boolean; loaded?: number; total?: number }) {
    for (const callback of this.listeners.get(type) ?? []) callback(event);
  }
}

class FakeXmlHttpRequest {
  static last: FakeXmlHttpRequest;
  upload = new FakeUploadTarget();
  status = 201;
  responseText = JSON.stringify(resume);
  withCredentials = false;
  method = "";
  url = "";
  headers: Record<string, string> = {};
  body: FormData | null = null;
  listeners = new Map<string, Array<() => void>>();

  constructor() { FakeXmlHttpRequest.last = this; }
  open(method: string, url: string) { this.method = method; this.url = url; }
  setRequestHeader(name: string, value: string) { this.headers[name] = value; }
  addEventListener(type: string, callback: () => void) {
    const values = this.listeners.get(type) ?? [];
    values.push(callback);
    this.listeners.set(type, values);
  }
  send(body: FormData) {
    this.body = body;
    this.upload.emit("progress", { lengthComputable: true, loaded: 50, total: 100 });
    for (const callback of this.listeners.get("load") ?? []) callback();
  }
}

test("resume metadata uses credentialed, uncached API calls and treats 404 as empty", async () => {
  const originalFetch = globalThis.fetch;
  const calls: Array<{ url: string; init?: RequestInit }> = [];
  try {
    globalThis.fetch = (async (input: URL | RequestInfo, init?: RequestInit) => {
      calls.push({ url: String(input), init });
      return calls.length === 1 ? Response.json(resume) : Response.json({}, { status: 404 });
    }) as typeof fetch;
    assert.deepEqual(await getCurrentResume(), resume);
    assert.equal(await getCurrentResume(), null);
    assert.match(calls[0].url, /\/api\/v1\/resume\/me$/);
    assert.equal(calls[0].init?.credentials, "include");
    assert.equal(calls[0].init?.cache, "no-store");
    assert.match(resumeApiUrl(), /\/api\/v1\/resume\/me$/);
  } finally {
    globalThis.fetch = originalFetch;
  }
});

test("upload sends the session CSRF token, supports create or replace, and reports progress", async () => {
  const originalFetch = globalThis.fetch;
  const originalXhr = (globalThis as unknown as { XMLHttpRequest?: typeof XMLHttpRequest }).XMLHttpRequest;
  const progress: number[] = [];
  try {
    clearCsrfTokenCache();
    globalThis.fetch = (async () => Response.json({ token: "csrf-token" })) as typeof fetch;
    (globalThis as unknown as { XMLHttpRequest: typeof XMLHttpRequest }).XMLHttpRequest = FakeXmlHttpRequest as unknown as typeof XMLHttpRequest;
    const file = new File(["test"], "resume.pdf", { type: "application/pdf" });
    await uploadResume(file, true, (value) => progress.push(value));
    const request = FakeXmlHttpRequest.last;
    assert.equal(request.method, "PUT");
    assert.match(request.url, /\/api\/v1\/resume\/me$/);
    assert.equal(request.withCredentials, true);
    assert.equal(request.headers["X-CSRF-TOKEN"], "csrf-token");
    assert.equal(request.body?.get("file") instanceof File, true);
    assert.deepEqual(progress, [50]);
  } finally {
    globalThis.fetch = originalFetch;
    const target = globalThis as unknown as { XMLHttpRequest?: typeof XMLHttpRequest };
    if (originalXhr) target.XMLHttpRequest = originalXhr;
    else delete target.XMLHttpRequest;
    clearCsrfTokenCache();
  }
});

test("problem codes map to fixed safe resume messages", () => {
  assert.equal(resumeApiSafeMessage("INVALID_RESUME_FILE", 400), "Upload a valid PDF or DOCX file.");
  assert.equal(resumeApiSafeMessage("RATE_LIMITED", 429), "Too many uploads. Please wait a little and try again.");
  assert.equal(resumeApiSafeMessage("UNKNOWN_PRIVATE_ERROR", 500), "We couldn't complete that resume request. Please try again.");
});
