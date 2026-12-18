import assert from "node:assert/strict";
import test from "node:test";

import { clearCsrfTokenCache } from "../lib/auth-api.ts";
import {
  BADGE_TEXT, clearCompanyDomain, confidenceText, confirmOptOut, contactTitle, discoverContact, domainText, FLAG_TEXT,
  findListings, looksLikeEmail, optOutStatus, percent, requestOptOutLink, setCompanyDomain, stepName, stepTone,
  tokenFromParam, TYPE_TEXT, type ContactView,
} from "../lib/contacts-api.ts";

function contact(overrides: Partial<ContactView> = {}): ContactView {
  return {
    id: "c1", email: "jobs@acme.example", name: null, role: null, type: "GENERIC_INBOX", source: "COMPANY_SITE",
    sourceUrl: "https://acme.example/careers", evidence: "Apply at jobs@acme.example", confidence: 0.8,
    verification: "PUBLISHED", badges: ["PUBLISHED_BY_EMPLOYER", "GENERIC_INBOX"], flags: [],
    checkedAt: "2026-12-07T00:00:00Z", fromThisListing: false, ...overrides,
  };
}

async function capture(run: () => Promise<unknown>) {
  const originalFetch = globalThis.fetch;
  const calls: Array<{ url: string; init?: RequestInit }> = [];
  try {
    clearCsrfTokenCache();
    globalThis.fetch = (async (input: URL | RequestInfo, init?: RequestInit) => {
      calls.push({ url: String(input), init });
      if (String(input).endsWith("/auth/csrf")) return Response.json({ token: "csrf" });
      if (String(input).includes("/opt-out/request")) return new Response(null, { status: 202 });
      return Response.json({});
    }) as typeof fetch;
    await run();
  } finally {
    globalThis.fetch = originalFetch;
  }
  return calls.filter((call) => !call.url.endsWith("/auth/csrf"));
}

test("the contact finder reads with the session and sends the CSRF token when it changes anything", async () => {
  const calls = await capture(async () => {
    await findListings("  Acme & Co ");
    await discoverContact("job-1");
    await setCompanyDomain("co/1", " acme.example ");
    await clearCompanyDomain("co/1");
  });

  assert.match(calls[0].url, /\/api\/v1\/contacts\/admin\/jobs\?company=Acme%20%26%20Co$/);
  assert.equal(calls[0].init?.credentials, "include");
  assert.equal(new Headers(calls[0].init?.headers).get("X-CSRF-TOKEN"), null);
  assert.match(calls[1].url, /\/contacts\/admin\/discover$/);
  assert.equal(calls[1].init?.body, JSON.stringify({ jobId: "job-1" }));
  assert.match(calls[2].url, /\/contacts\/admin\/companies\/co%2F1\/domain$/);
  assert.equal(calls[2].init?.method, "PUT");
  assert.equal(calls[2].init?.body, JSON.stringify({ domain: "acme.example" }));
  assert.equal(calls[3].init?.method, "DELETE");
  for (const call of calls.slice(1)) assert.equal(new Headers(call.init?.headers).get("X-CSRF-TOKEN"), "csrf");
});

test("opting out needs no account but still sends the CSRF token", async () => {
  const calls = await capture(async () => {
    await optOutStatus("o1.a+b");
    await confirmOptOut("o1.token", true);
    await requestOptOutLink("  someone@acme.example ");
  });

  assert.match(calls[0].url, /\/api\/v1\/opt-out\?t=o1\.a%2Bb$/);
  assert.equal(calls[1].init?.body, JSON.stringify({ token: "o1.token", deleteData: true }));
  assert.equal(calls[2].init?.body, JSON.stringify({ email: "someone@acme.example" }));
  for (const call of calls.slice(1)) assert.equal(new Headers(call.init?.headers).get("X-CSRF-TOKEN"), "csrf");
});

test("no label calls an address verified", () => {
  for (const text of [...Object.values(BADGE_TEXT), ...Object.values(FLAG_TEXT), ...Object.values(TYPE_TEXT)]) {
    assert.doesNotMatch(text, /verif/i);
  }
  assert.equal(BADGE_TEXT.CHECKED_BY_LUMIO, "Checked by Pentalamp team");
});

test("contacts read as a person or a mailbox, with an estimated confidence", () => {
  assert.equal(contactTitle(contact()), "Hiring inbox");
  assert.equal(contactTitle(contact({ name: "Asha Rao", role: "Talent Partner", type: "RECRUITER" })), "Asha Rao, Talent Partner");
  assert.equal(contactTitle(contact({ name: "Asha Rao", type: "RECRUITER" })), "Asha Rao");
  assert.equal(confidenceText(0.854), "85% confidence");
  assert.equal(percent(0.4167), "42%");
  assert.equal(domainText("acme.example", "CAREERS_PAGE"), "acme.example (from its careers page)");
  assert.equal(domainText(null, null), "Not known yet");
});

test("steps are named and toned by what happened", () => {
  assert.equal(stepName("COMPANY_SITE"), "Employer's site");
  assert.equal(stepName("SOMETHING_NEW"), "SOMETHING_NEW");
  assert.equal(stepTone("FOUND"), "good");
  assert.equal(stepTone("DONE"), "good");
  assert.equal(stepTone("SKIPPED"), "quiet");
  assert.equal(stepTone("NONE"), "quiet");
  assert.equal(stepTone("BLOCKED"), "bad");
});

test("the opt-out page reads one token and checks an address loosely", () => {
  assert.equal(tokenFromParam(undefined), "");
  assert.equal(tokenFromParam([" o1.a ", "o1.b"]), "o1.a");
  assert.equal(tokenFromParam("o1.c"), "o1.c");
  assert.equal(looksLikeEmail(" jobs@acme.example "), true);
  assert.equal(looksLikeEmail("not an address"), false);
  assert.equal(looksLikeEmail("a@b"), false);
});
