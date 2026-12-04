import assert from "node:assert/strict";
import test from "node:test";

import { clearCsrfTokenCache } from "../lib/auth-api.ts";
import { startResumeExtraction } from "../lib/resume-extraction-api.ts";

test("starting extraction sends the CSRF token although it has no body", async () => {
  const originalFetch = globalThis.fetch;
  let sent: Headers | undefined;
  try {
    clearCsrfTokenCache();
    globalThis.fetch = (async (input: URL | RequestInfo, init?: RequestInit) => {
      if (String(input).endsWith("/auth/csrf")) return Response.json({ token: "csrf" });
      sent = new Headers(init?.headers);
      return Response.json({});
    }) as typeof fetch;
    await startResumeExtraction();
    assert.equal(sent?.get("X-CSRF-TOKEN"), "csrf");
  } finally {
    globalThis.fetch = originalFetch;
    clearCsrfTokenCache();
  }
});
