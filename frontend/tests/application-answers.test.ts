import assert from "node:assert/strict";
import test from "node:test";

import {
  answerProblems, cleanDetails, deleteAnswer, getApplicationAnswers, parseCountries, saveAnswer, saveAnswerDetails,
  type AnswerDetails,
} from "../lib/application-answers-api.ts";
import { clearCsrfTokenCache } from "../lib/auth-api.ts";

const none: AnswerDetails = {
  phone: null, linkedinUrl: null, githubUrl: null, portfolioUrl: null, noticePeriod: null, expectedPay: null,
  currentPay: null, workCountries: [], willingToRelocate: null,
};

test("every change to saved answers carries the session and the CSRF token", async () => {
  const originalFetch = globalThis.fetch;
  const calls: Array<{ url: string; init?: RequestInit }> = [];
  try {
    clearCsrfTokenCache();
    globalThis.fetch = (async (input: URL | RequestInfo, init?: RequestInit) => {
      calls.push({ url: String(input), init });
      if (String(input).endsWith("/auth/csrf")) return Response.json({ token: "csrf" });
      if (init?.method === "DELETE") return new Response(null, { status: 204 });
      return Response.json({});
    }) as typeof fetch;

    await getApplicationAnswers();
    await saveAnswerDetails({ ...none, phone: "+91 90000 00000" });
    await saveAnswer("Why us?", "Because");
    await deleteAnswer("a1");

    const api = calls.filter((call) => !call.url.endsWith("/auth/csrf"));
    assert.deepEqual(api.map((call) => call.init?.method ?? "GET"), ["GET", "PUT", "POST", "DELETE"]);
    assert.match(api[3].url, /\/application-answers\/saved\/a1$/);
    for (const call of api) assert.equal(call.init?.credentials, "include");
    for (const call of api.slice(1)) assert.equal(new Headers(call.init?.headers).get("X-CSRF-TOKEN"), "csrf");
    assert.deepEqual(JSON.parse(String(api[2].init?.body)), { question: "Why us?", answer: "Because" });
  } finally {
    globalThis.fetch = originalFetch;
    clearCsrfTokenCache();
  }
});

test("a form is refused only for what would not be usable on an application", () => {
  assert.deepEqual(answerProblems(none), {});
  assert.deepEqual(answerProblems({
    ...none, phone: "+91 90000-00000", linkedinUrl: "linkedin.com/in/jo", githubUrl: "https://www.github.com/jo", portfolioUrl: "jo.dev",
  }), {});
  assert.deepEqual(Object.keys(answerProblems({
    ...none, phone: "call me", linkedinUrl: "https://linkedin.com.evil.example/in/jo", githubUrl: "jo", portfolioUrl: "javascript:alert(1)",
  })), ["phone", "linkedinUrl", "githubUrl", "portfolioUrl"]);
});

test("countries are split on commas without repeats", () => {
  assert.deepEqual(parseCountries(" India, india ,  United   Kingdom,,"), ["India", "United Kingdom"]);
  assert.equal(parseCountries(Array.from({ length: 14 }, (_, n) => `c${n}`).join(",")).length, 10);
  assert.deepEqual(parseCountries(""), []);
});

test("blank text counts as no answer, and 'no' to relocating is kept", () => {
  const cleaned = cleanDetails({ ...none, phone: "  ", noticePeriod: " 30 days ", willingToRelocate: false });
  assert.equal(cleaned.phone, null);
  assert.equal(cleaned.noticePeriod, "30 days");
  assert.equal(cleaned.willingToRelocate, false);
});
