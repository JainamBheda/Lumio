import assert from "node:assert/strict";
import test from "node:test";

import { applicationCount, bestMatches, DASHBOARD_MATCHES, nextStep } from "../lib/dashboard.ts";

test("the dashboard reads the first few stored matches, best first, with the session cookie", async () => {
  const originalFetch = globalThis.fetch; const calls: Array<{ url: string; init?: RequestInit }> = [];
  try {
    globalThis.fetch = (async (input: URL | RequestInfo, init?: RequestInit) => {
      calls.push({ url: String(input), init });
      return Response.json({ items: [], nextCursor: null, counts: { matches: 0, saved: 0, hidden: 0 },
        status: { hasSkills: false, hasTargetTitles: false, scoreVersion: "v", defaultLevel: "ANY", aboveLevel: 0 } });
    }) as typeof fetch;
    await bestMatches();
    const url = new URL(calls[0].url);
    assert.equal(url.pathname, "/api/v1/matches");
    assert.equal(url.searchParams.get("tab"), "MATCHES");
    assert.equal(url.searchParams.get("limit"), String(DASHBOARD_MATCHES));
    assert.equal(url.searchParams.get("cursor"), null);
    assert.equal(calls[0].init?.credentials, "include");
  } finally { globalThis.fetch = originalFetch; }
});

test("applications are counted across every stage", () => {
  assert.equal(applicationCount({ applicationsByStage: {} }), 0);
  assert.equal(applicationCount({ applicationsByStage: { SAVED: 2, APPLIED: 3, REJECTED: 1 } }), 6);
});

test("the next step asks for the resume first, then a first application, then upkeep", () => {
  assert.equal(nextStep({ confirmed: false }, 4).href, "/resume");
  assert.equal(nextStep({ confirmed: true }, 0).href, "/jobs");
  assert.equal(nextStep({ confirmed: true }, 2).href, "/applications");
});
