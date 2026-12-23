import assert from "node:assert/strict";
import test from "node:test";

import { clearCsrfTokenCache } from "../lib/auth-api.ts";
import { designedCvFilename, downloadDesignedCv, lookKey, parseLook } from "../lib/resume-design-api.ts";
import { correctResumeReview, getResumeSuggestions, type ResumeSuggestion, type ReviewData } from "../lib/resume-extraction-api.ts";
import {
  applySuggestions, checkEntries, checkEntry, completeUrl, CONTACT_FIELDS, countLabel, dateRange, emptyEntry, evidenceFor, skillsFrom, suggestionPlace,
} from "../lib/resume-workspace.ts";

const review = (): ReviewData => ({
  identity: { fullName: "Asha Rao", email: "asha@example.com", phone: null, summary: "Likes tests" },
  education: [],
  experience: [{ company: "Beta Labs", responsibilities: ["built one", "built one", "Built two"] }],
  projects: [], skills: ["Java", "Javascript", "java"], certifications: [], achievements: [],
});
const change = (patch: Partial<ResumeSuggestion>): ResumeSuggestion =>
  ({ section: "experience", index: 0, field: "responsibilities", item: 0, before: "built one", after: "Built one", reasons: [], ...patch });

test("cards say how much was found", () => {
  assert.equal(countLabel(review(), "contact"), "2 of 5 found");
  assert.equal(countLabel(review(), "experience"), "1 role");
  assert.equal(countLabel(review(), "skills"), "3 skills");
  assert.equal(countLabel(review(), "projects"), "Nothing yet");
  // Reviews saved before a headline and summary were read have neither key.
  assert.equal(countLabel({ ...review(), identity: {} }, "summary"), "Nothing yet");
  assert.equal(dateRange("2024-06", "Present"), "Jun 2024 – Present");
  assert.equal(dateRange(undefined, "2024"), "2024");
});

test("fields the server would refuse are named before saving", () => {
  const { entry, errors } = checkEntry(CONTACT_FIELDS, {
    fullName: " Asha ", email: "asha@", gitHub: "github.com/asha", portfolio: "my site", otherProfessionalLinks: ["leetcode.com/asha", " "], phone: "",
  });
  assert.equal(entry.fullName, "Asha");
  assert.equal(entry.phone, null);
  assert.equal(entry.gitHub, "https://github.com/asha");
  assert.deepEqual(entry.otherProfessionalLinks, ["https://leetcode.com/asha"]);
  assert.deepEqual(Object.keys(errors).sort(), ["email", "portfolio"]);
  assert.equal(completeUrl("http://a.example/x"), "http://a.example/x");
});

test("list entries are checked by place and empty ones are dropped", () => {
  const { entries, errors } = checkEntries("experience", [
    emptyEntry("experience"), { ...emptyEntry("experience"), company: "Beta", startDate: "06/2024", endDate: "present" },
    { ...emptyEntry("experience"), responsibilities: ["x".repeat(1001)] },
  ]);
  assert.equal(entries.length, 2);
  assert.deepEqual(Object.keys(errors), ["1.startDate", "2.responsibilities"]);
  for (const date of ["2024", "2024-06", "June 2024", "Present"]) {
    assert.deepEqual(checkEntries("experience", [{ startDate: date }]).errors, {}, date);
  }
});

test("skills are kept once each", () => {
  assert.deepEqual(skillsFrom("Java\n java \n\nC++\nC"), ["Java", "C++", "C"]);
});

test("evidence is found by value, not by place", () => {
  const value = { extractedValue: "Beta Labs", normalizedValue: "Beta Labs", evidenceSnippet: "Beta Labs | Developer" };
  const extracted = [{ company: null, responsibilities: [] }, { company: value }];
  assert.equal(evidenceFor(extracted, " Beta Labs ")?.evidenceSnippet, "Beta Labs | Developer");
  assert.equal(evidenceFor(extracted, "Beta"), null);
  assert.equal(evidenceFor(extracted, ""), null);
  assert.equal(evidenceFor(undefined, "Beta"), null);
});

test("only accepted suggestions are applied, and only where the text is still the same", () => {
  const before = review();
  const { review: after, applied } = applySuggestions(before, [
    change({}), change({ item: 1, after: "" }), change({ item: 2, before: "Built something else", after: "Nope" }),
    change({ section: "skills", index: 1, field: null, item: null, before: "Javascript", after: "JavaScript" }),
    change({ section: "skills", index: 2, field: null, item: null, before: "java", after: "" }),
    change({ section: "identity", field: "summary", item: null, before: "Likes tests", after: "Likes good tests" }),
    change({ index: 9 }),
  ]);
  assert.equal(applied, 5);
  assert.deepEqual(after.experience[0].responsibilities, ["Built one", "Built two"]);
  assert.deepEqual(after.skills, ["Java", "JavaScript"]);
  assert.equal(after.identity.summary, "Likes good tests");
  assert.deepEqual(before, review());
  assert.equal(suggestionPlace(before, change({})), "Experience · Beta Labs");
});

test("an unknown saved design falls back to the default", () => {
  assert.deepEqual(parseLook(null), { layout: "CLASSIC", accent: "BLACK" });
  assert.deepEqual(parseLook("NEON:BLUE"), { layout: "CLASSIC", accent: "BLUE" });
  assert.deepEqual(parseLook(lookKey({ layout: "COMPACT", accent: "GREEN" })), { layout: "COMPACT", accent: "GREEN" });
  assert.equal(designedCvFilename("Asha / Rao", "PDF"), "Asha Rao - CV.pdf");
  assert.equal(designedCvFilename(null, "DOCX"), "CV.docx");
});

test("corrections, suggestions and designed files use their own addresses", async () => {
  const original = globalThis.fetch;
  const calls: { url: string; method: string; token: string | null }[] = [];
  try {
    clearCsrfTokenCache();
    globalThis.fetch = (async (input: URL | RequestInfo, init?: RequestInit) => {
      if (String(input).endsWith("/auth/csrf")) return Response.json({ token: "csrf" });
      calls.push({ url: String(input), method: init?.method ?? "GET", token: new Headers(init?.headers).get("X-CSRF-TOKEN") });
      if (calls.length === 4) return Response.json({ detail: "Review and confirm your CV details first.", code: "CONFLICT" }, { status: 409 });
      return Response.json([]);
    }) as typeof fetch;
    await correctResumeReview(review());
    await getResumeSuggestions();
    await downloadDesignedCv({ layout: "CENTERED", accent: "BLUE" }, "PDF");
    await assert.rejects(downloadDesignedCv({ layout: "CLASSIC", accent: "BLACK" }, "DOCX"), /confirm your CV details first/);
    assert.match(calls[0].url, /\/api\/v1\/resume\/me\/extraction\/confirmed$/);
    assert.deepEqual([calls[0].method, calls[0].token], ["PUT", "csrf"]);
    assert.match(calls[1].url, /\/extraction\/suggestions$/);
    assert.match(calls[2].url, /\/resume\/me\/designed\/file\?format=PDF&layout=CENTERED&accent=BLUE$/);
  } finally {
    globalThis.fetch = original;
    clearCsrfTokenCache();
  }
});
