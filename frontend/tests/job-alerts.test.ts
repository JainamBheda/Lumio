import assert from "node:assert/strict";
import test from "node:test";

import { clearCsrfTokenCache } from "../lib/auth-api.ts";
import { alertStateText, chooseJobAlerts, getJobAlerts, stopJobAlerts, type JobAlertSettings } from "../lib/job-alerts-api.ts";

const off: JobAlertSettings = { available: true, frequency: "OFF", addressProven: true, hasSkills: true, nextAt: null, lastSentAt: null };

async function withFetch(reply: (url: string, init?: RequestInit) => Response, run: () => Promise<void>) {
  const originalFetch = globalThis.fetch;
  try {
    clearCsrfTokenCache();
    globalThis.fetch = (async (input: URL | RequestInfo, init?: RequestInit) => String(input).endsWith("/auth/csrf")
      ? Response.json({ token: "csrf" }) : reply(String(input), init)) as typeof fetch;
    await run();
  } finally {
    globalThis.fetch = originalFetch;
    clearCsrfTokenCache();
  }
}

test("choosing how often sends the session, the CSRF token and the choice", async () => {
  const calls: Array<{ url: string; init?: RequestInit }> = [];
  await withFetch((url, init) => { calls.push({ url, init }); return Response.json(off); }, async () => {
    await getJobAlerts();
    await chooseJobAlerts("WEEKLY");
  });
  assert.deepEqual(calls.map((call) => call.init?.method ?? "GET"), ["GET", "PUT"]);
  assert.ok(calls.every((call) => call.url.endsWith("/api/v1/job-alerts") && call.init?.credentials === "include"));
  assert.equal(calls[1].init?.body, "{\"frequency\":\"WEEKLY\"}");
  assert.equal(new Headers(calls[1].init?.headers).get("X-CSRF-TOKEN"), "csrf");
});

test("the link from an email stops alerts; a bad link is told apart from a failure", async () => {
  const urls: string[] = [];
  await withFetch((url) => { urls.push(url); return new Response(null, { status: 200 }); }, async () => {
    assert.equal(await stopJobAlerts("ja1.a&b"), true);
  });
  assert.match(urls[0], /\/api\/v1\/job-alerts\/one-click\?t=ja1\.a%26b$/);
  await withFetch(() => new Response(null, { status: 400 }), async () => assert.equal(await stopJobAlerts("x"), false));
  await withFetch(() => Response.json({ detail: "Down." }, { status: 503 }), async () => {
    await assert.rejects(stopJobAlerts("x"), /Down\./);
  });
});

test("the card says when the next email can come", () => {
  const day = (iso: string) => iso.slice(0, 10);
  assert.equal(alertStateText(off, day), "");
  assert.equal(alertStateText({ ...off, frequency: "DAILY", nextAt: "2026-12-20T02:30:00Z" }, day),
    "Next check: 2026-12-20. You get an email only if there are new matches.");
});
