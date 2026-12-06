import assert from "node:assert/strict";
import test from "node:test";

import { clearCsrfTokenCache } from "../lib/auth-api.ts";
import {
  addEntries, cleanList, fieldMessages, formatMonths, getMatchProfile, monthsToYears, saveMatchProfile, toInput, yearsToMonths,
  type MatchProfile,
} from "../lib/match-profile-api.ts";

const profile: MatchProfile = {
  resumeConfirmed: true,
  targetTitles: ["Backend Engineer"],
  skills: [{ name: "Java", source: "RESUME", months: 12 }, { name: "TypeScript", source: "CANDIDATE", months: null }],
  experience: { months: 40, edited: true, resumeMonths: 12, internshipMonths: 3, undatedEntries: 0 },
  seniority: "MID", seniorityEdited: false,
  locations: ["Pune"], workModes: ["REMOTE"],
  achievements: [
    { id: "aaaaaaaaaaaa", text: "Cut p95 latency by 40%", origin: "Experience · Backend Engineer at Acme", metrics: ["40%"], hidden: false, added: false },
    { id: "bbbbbbbbbbbb", text: "Reached 1,000 users", origin: "Project · Job board", metrics: ["1,000 users"], hidden: true, added: false },
    { id: "cccccccccccc", text: "Mentored five juniors", origin: "Added by you", metrics: [], hidden: false, added: true },
  ],
};

test("months read as years and months, and unknown stays unknown", () => {
  assert.equal(formatMonths(null), "Not known");
  assert.equal(formatMonths(0), "None yet");
  assert.equal(formatMonths(1), "1 month");
  assert.equal(formatMonths(5), "5 months");
  assert.equal(formatMonths(12), "1 year");
  assert.equal(formatMonths(27), "2 years 3 months");
  assert.equal(formatMonths(13), "1 year 1 month");
});

test("typed years become whole months, and bad input is explained", () => {
  assert.deepEqual(yearsToMonths(""), { months: null, error: null });
  assert.deepEqual(yearsToMonths(" 2 "), { months: 24, error: null });
  assert.deepEqual(yearsToMonths("1.5"), { months: 18, error: null });
  assert.deepEqual(yearsToMonths("1,5"), { months: 18, error: null });
  assert.equal(yearsToMonths("two").error, "Enter years as a number, such as 1.5.");
  assert.equal(yearsToMonths("-1").error, "Enter years as a number, such as 1.5.");
  assert.equal(yearsToMonths("61").error, "Enter 60 years or fewer.");
  assert.equal(monthsToYears(40), "3.3");
  assert.equal(monthsToYears(24), "2");
  assert.equal(monthsToYears(null), "");
  assert.equal(yearsToMonths(monthsToYears(40)).months, 40);
});

test("lists are trimmed, deduplicated without regard to case, and capped", () => {
  assert.deepEqual(cleanList(["  React ", "react", "", "Node.js", "  "], 10, 60), ["React", "Node.js"]);
  assert.deepEqual(cleanList(["a", "b", "c"], 2, 60), ["a", "b"]);
  assert.deepEqual(cleanList(["x".repeat(70)], 5, 60), ["x".repeat(60)]);
  assert.deepEqual(addEntries(["Java"], "SQL, docker ,java", 10, 60), ["Java", "SQL", "docker"]);
});

test("saving an unchanged profile sends only the candidate's own changes", () => {
  assert.deepEqual(toInput(profile), {
    targetTitles: ["Backend Engineer"],
    skills: ["Java", "TypeScript"],
    experienceMonths: 40,
    seniority: null,
    locations: ["Pune"],
    workModes: ["REMOTE"],
    hiddenAchievements: ["bbbbbbbbbbbb"],
    addedAchievements: ["Mentored five juniors"],
  });
  const fromResume = toInput({ ...profile, experience: { ...profile.experience, edited: false, months: 12 }, seniorityEdited: true, seniority: "SENIOR" });
  assert.equal(fromResume.experienceMonths, null);
  assert.equal(fromResume.seniority, "SENIOR");
});

test("validation errors become one message per field", () => {
  assert.deepEqual(fieldMessages(["workModes[0]", "workModes[1]", "experienceMonths", "unknown"]), [
    "Choose from the listed work modes.",
    "Enter between 0 and 60 years.",
  ]);
  assert.deepEqual(fieldMessages(["saveMatchProfile.request.skills[2]"]), ["Use up to 80 skills of 60 characters or fewer."]);
});

test("the profile is read and saved with the session and CSRF contract", async () => {
  const originalFetch = globalThis.fetch; const calls: Array<{ url: string; init?: RequestInit }> = [];
  try {
    clearCsrfTokenCache();
    globalThis.fetch = (async (input: URL | RequestInfo, init?: RequestInit) => {
      calls.push({ url: String(input), init });
      if (String(input).endsWith("/auth/csrf")) return Response.json({ token: "csrf" });
      return Response.json(profile);
    }) as typeof fetch;
    const loaded = await getMatchProfile();
    assert.equal(loaded.seniority, "MID");
    assert.equal(calls[0].init?.credentials, "include");
    await saveMatchProfile(toInput(profile));
    const save = calls.find((call) => call.init?.method === "PUT");
    assert.ok(save);
    assert.match(save.url, /\/api\/v1\/profile\/me\/match-profile$/);
    assert.equal(new Headers(save.init?.headers).get("X-CSRF-TOKEN"), "csrf");
    assert.equal(new Headers(save.init?.headers).get("Content-Type"), "application/json");
    assert.deepEqual(JSON.parse(String(save.init?.body)).hiddenAchievements, ["bbbbbbbbbbbb"]);
  } finally { globalThis.fetch = originalFetch; clearCsrfTokenCache(); }
});
