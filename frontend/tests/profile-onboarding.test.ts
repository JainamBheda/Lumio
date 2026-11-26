import assert from "node:assert/strict";
import test from "node:test";

import { EMPTY_PROFILE, validateOnboardingStep } from "../lib/profile-onboarding.ts";
import { getCandidateProfile, saveCandidateProfile, type CandidateProfileInput } from "../lib/profile-api.ts";

test("about-you step requires identity and education while leaving institution and location optional", () => {
  assert.deepEqual(validateOnboardingStep(EMPTY_PROFILE, 0), {
    fullName: "Enter your name.",
    graduationYear: "Choose your graduation year.",
    degree: "Enter your degree.",
    fieldOfStudy: "Enter your field of study.",
  });

  const profile = {
    ...EMPTY_PROFILE,
    fullName: "Taylor",
    graduationYear: 2025,
    degree: "BSc",
    fieldOfStudy: "Computing",
  };
  assert.deepEqual(validateOnboardingStep(profile, 0), {});
});

test("preferences step blocks progress until all required preference groups are set", () => {
  assert.deepEqual(validateOnboardingStep(EMPTY_PROFILE, 1), {
    targetRoles: "Add at least one target role.",
    employmentTypes: "Choose at least one employment type.",
    experienceBand: "Choose an experience band.",
    preferredWorkModes: "Choose at least one work mode.",
  });
});

test("profile GET uses credentialed, uncached request to the versioned API", async () => {
  const originalFetch = globalThis.fetch;
  let requested = "";
  try {
    globalThis.fetch = (async (input: URL | RequestInfo) => {
      requested = String(input);
      return Response.json({ complete: false, completenessPercent: 0 });
    }) as typeof fetch;
    const result = await getCandidateProfile();
    assert.match(requested, /\/api\/v1\/profile\/me$/);
    assert.equal(result.complete, false);
  } finally {
    globalThis.fetch = originalFetch;
  }
});

test("profile save gets CSRF then persists current step and user supplied fields", async () => {
  const originalFetch = globalThis.fetch;
  const calls: Array<{ url: string; init?: RequestInit }> = [];
  const input: CandidateProfileInput = {
    ...EMPTY_PROFILE,
    fullName: "Taylor",
    savedStep: 1,
  };
  try {
    globalThis.fetch = (async (url: URL | RequestInfo, init?: RequestInit) => {
      calls.push({ url: String(url), init });
      if (calls.length === 1) return Response.json({ token: "csrf-token" });
      return Response.json({ ...input, completenessPercent: 12, complete: false });
    }) as typeof fetch;
    await saveCandidateProfile(input);
    assert.match(calls[0].url, /\/api\/v1\/auth\/csrf$/);
    assert.equal(calls[1].init?.method, "PUT");
    assert.equal((calls[1].init?.headers as Record<string, string>)["X-CSRF-TOKEN"], "csrf-token");
    assert.deepEqual(JSON.parse(String(calls[1].init?.body)), input);
  } finally {
    globalThis.fetch = originalFetch;
  }
});
