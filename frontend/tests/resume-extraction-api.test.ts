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

test("blank lines left over from editing are removed before saving", async () => {
  const { withoutBlankItems } = await import("../lib/resume-extraction-api.ts");
  const cleaned = withoutBlankItems({
    identity: { fullName: "Asha", otherProfessionalLinks: [""] },
    education: [],
    experience: [{ company: "Example", responsibilities: ["Built APIs", "", " Wrote tests "] }],
    projects: [],
    skills: ["Java", " "],
    certifications: [],
    achievements: [],
  });

  assert.deepEqual(cleaned.identity.otherProfessionalLinks, []);
  assert.deepEqual(cleaned.experience[0], { company: "Example", responsibilities: ["Built APIs", "Wrote tests"] });
  assert.deepEqual(cleaned.skills, ["Java"]);
});
