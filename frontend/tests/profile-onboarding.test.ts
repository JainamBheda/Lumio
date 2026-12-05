import assert from "node:assert/strict";
import test from "node:test";

import { EMPTY_PROFILE, onboardingRedirect, parseTargetRoles, profileFromResume, validateOnboardingStep } from "../lib/profile-onboarding.ts";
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

test("an incomplete profile is sent to onboarding and a complete one can still edit it", () => {
  assert.equal(onboardingRedirect(false, "/jobs"), "/onboarding");
  assert.equal(onboardingRedirect(false, "/onboarding"), null);
  assert.equal(onboardingRedirect(true, "/onboarding"), null);
  assert.equal(onboardingRedirect(true, "/jobs"), null);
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
    const saved = JSON.parse(String(calls[1].init?.body));
    assert.equal(saved.experienceBand, null);
    assert.equal(saved.institution, null);
    assert.equal(saved.location, null);
    assert.deepEqual({ ...saved, experienceBand: "", institution: "", location: "" }, input);
  } finally {
    globalThis.fetch = originalFetch;
  }
});

test("profile validation maps safe backend field names to friendly text without echoing submitted values", async () => {
  const originalFetch = globalThis.fetch;
  const input: CandidateProfileInput = { ...EMPTY_PROFILE, savedStep: 0 };
  try {
    globalThis.fetch = (async (_url: URL | RequestInfo, init?: RequestInit) => {
      if (!init?.method) return Response.json({ token: "csrf-token" });
      return Response.json({
        detail: "Request validation failed.",
        violations: [
          { field: "experienceBand", code: "Pattern", message: "Invalid value." },
          { field: "employmentTypes[0]", code: "Pattern", message: "Invalid value." },
        ],
        submittedValue: "private input",
      }, { status: 400 });
    }) as typeof fetch;
    await assert.rejects(saveCandidateProfile(input), (error: unknown) => {
      assert.equal((error as Error).message, "Request validation failed.");
      assert.equal((error as { fieldErrors: Record<string, string> }).fieldErrors.experienceBand, "Choose an experience band from the list.");
      assert.equal((error as { fieldErrors: Record<string, string> }).fieldErrors.employmentTypes, "Choose from the listed employment types.");
      assert.equal(JSON.stringify(error).includes("private input"), false);
      return true;
    });
  } finally {
    globalThis.fetch = originalFetch;
  }
});

test("target roles keep the words inside a role and ignore a trailing space or comma", () => {
  assert.deepEqual(parseTargetRoles("Software "), ["Software"]);
  assert.deepEqual(parseTargetRoles("Software Engineer, Data Analyst, "), ["Software Engineer", "Data Analyst"]);
  assert.equal(validateOnboardingStep({ ...EMPTY_PROFILE, targetRoles: ["a".repeat(81)] }, 1).targetRoles,
    "Keep each role to 80 characters or fewer.");
});

const resumeDetails = {
  identity: { fullName: "ASHA D'SOUZA", location: "Pune, India" },
  education: [
    { degree: "Higher Secondary School", specialization: "Science", institution: "Example Junior College", endDate: "Apr 2022" },
    { degree: "B.Tech", specialization: "Computer Engineering", institution: "Example College", endDate: "Jun 2026" },
  ],
  experience: [{ designation: "Software Engineer Intern" }],
  projects: [],
  skills: [],
  certifications: [],
  achievements: [],
};

test("resume details fill the profile from the highest qualification without choosing preferences", () => {
  const { profile, filled } = profileFromResume(EMPTY_PROFILE, resumeDetails);

  assert.deepEqual(profile, {
    ...EMPTY_PROFILE,
    fullName: "Asha D'Souza",
    graduationYear: 2026,
    degree: "B.Tech",
    fieldOfStudy: "Computer Engineering",
    institution: "Example College",
    location: "Pune, India",
    targetRoles: ["Software Engineer"],
  });
  assert.equal(filled.length, 7);
});

test("resume details never replace what the candidate already entered", () => {
  const entered = { ...EMPTY_PROFILE, fullName: "Asha", graduationYear: 2025, targetRoles: ["Designer"] };
  const { profile, filled } = profileFromResume(entered, resumeDetails);

  assert.equal(profile.fullName, "Asha");
  assert.equal(profile.graduationYear, 2025);
  assert.deepEqual(profile.targetRoles, ["Designer"]);
  assert.deepEqual(filled, ["Degree", "Field of study", "Institution", "Location"]);
});

test("a resume with nothing readable leaves the profile unchanged", () => {
  const empty = { identity: {}, education: [], experience: [], projects: [], skills: [], certifications: [], achievements: [] };
  assert.deepEqual(profileFromResume(EMPTY_PROFILE, empty), { profile: EMPTY_PROFILE, filled: [] });
});
