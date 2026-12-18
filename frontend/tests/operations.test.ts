import assert from "node:assert/strict";
import test from "node:test";

import { clearCsrfTokenCache } from "../lib/auth-api.ts";
import {
  boardSearch, companySizeText, headquartersText, loadCompanyLogo, outreachOperations, startBoardSearch, wikidataUrl,
  type BoardSearchRun, type OutreachOperations,
} from "../lib/career-api.ts";
import { stepName } from "../lib/contacts-api.ts";
import {
  checkOutcomeText, durationText, headline, readyShare, runActive, runScheduled, runSummary, scheduleText,
  softwareRolesText, sortedCounts, usdText,
} from "../lib/operations.ts";

function run(overrides: Partial<BoardSearchRun> = {}): BoardSearchRun {
  return {
    id: "r1", requestedBy: "ops@example.com", providers: ["LEVER"], revalidate: false, status: "COMPLETED", indexId: "CC-MAIN-2026-49",
    urlsRead: 4, boardsFound: 3, boardsChecked: 3, sourcesAdded: 1, sourcesDisabled: 0, notes: null, error: null,
    createdAt: "2026-12-08T00:00:00Z", startedAt: "2026-12-08T00:00:01Z", completedAt: "2026-12-08T00:01:00Z", ...overrides,
  };
}

function ops(overrides: Partial<OutreachOperations["drafting"]> = {}): OutreachOperations {
  return {
    days: 30, since: "2026-11-08T00:00:00Z",
    contacts: { days: 30, runs: 12, found: 5, generic: 4, needsUser: 3, p50Ms: 900, p95Ms: 4000, steps: [] },
    drafting: {
      drafts: { READY: 6, SENT: 2, NEEDS_USER: 3, FAILED: 1, QUEUED: 1 }, readyBy: { TEMPLATE: 8 }, timedDrafts: 8,
      readyP50Ms: 4200, readyP95Ms: 95_000, draftProblems: [], sends: { SENT: 2 }, sendErrors: [{ code: "GMAIL_429", count: 1 }],
      pausedQueues: [], ...overrides,
    },
    ai: { calls: 0, completed: 0, failed: 0, rejected: 0, inputTokens: 0, cachedInputTokens: 0, outputTokens: 0, estimatedCost: 0, tokensPerCall: null, costPerReadyDraft: null },
    credits: { spent: 8, spends: 8, refunded: 4, granted: 45, toppedUp: 0, adjusted: 0, heldNow: 1 },
  };
}

test("board search runs are summarised without inventing counts", () => {
  assert.equal(runSummary(run()), "4 index records read · 3 boards found · 3 checked · 1 source added");
  assert.equal(runSummary(run({ revalidate: true, sourcesDisabled: 2 })).endsWith("· 2 disabled"), true);
  assert.equal(runSummary(run({ status: "QUEUED" })), "Waiting to start.");
  assert.equal(runActive(run({ status: "RUNNING" })), true);
  assert.equal(runActive(run()), false);
  assert.equal(checkOutcomeText("NO_INDIA"), "No roles in India");
  assert.equal(checkOutcomeText("LEFT_OUT"), "Left out of this run");
  assert.equal(checkOutcomeText("SOMETHING"), "SOMETHING");
  assert.equal(runScheduled(run()), false);
  assert.equal(runScheduled(run({ requestedBy: "system:board-schedule" })), true);
});

test("a board's software roles are shown only when they were counted", () => {
  assert.equal(softwareRolesText({ softwareListings: 12, fresherSoftwareListings: 3 }), "12 (3 for freshers)");
  assert.equal(softwareRolesText({ softwareListings: 0, fresherSoftwareListings: 0 }), "0");
  assert.equal(softwareRolesText({ softwareListings: null, fresherSoftwareListings: null }), "–");
});

test("the board search schedule says what starts by itself, and why nothing does", () => {
  const label = (provider: string) => provider.toLowerCase();
  assert.match(scheduleText({ everyDays: 7, providers: ["LEVER", "ASHBY"] }, label), /every week for lever, ashby\. .*without a review/);
  assert.match(scheduleText({ everyDays: 14, providers: ["LEVER"] }, label), /every 14 days for lever/);
  assert.match(scheduleText({ everyDays: 7, providers: [] }, label), /LUMIO_JOB_APPROVED_PROVIDERS/);
  assert.match(scheduleText({ everyDays: 0, providers: ["LEVER"] }, label), /only when you start them/);
});

test("operations figures read plainly", () => {
  assert.equal(durationText(850), "850 ms");
  assert.equal(durationText(4200), "4.2 s");
  assert.equal(durationText(95_000), "1.6 min");
  assert.equal(durationText(7_200_000), "2 h");
  assert.equal(usdText(null), "–");
  assert.equal(usdText(0.0042), "$0.0042");
  assert.equal(usdText(1.5), "$1.50");
  assert.deepEqual(sortedCounts({ QUEUED: 1, READY: 6, NEEDS_USER: 3 }, { NEEDS_USER: "Needs the candidate" }),
    [["Ready", 6], ["Needs the candidate", 3], ["Queued", 1]]);
  // Ready share counts only drafts that finished: 8 ready or sent of 12.
  assert.equal(readyShare(ops().drafting.drafts), 8 / 12);
  assert.equal(readyShare({ QUEUED: 2 }), null);
  const tiles = headline(ops());
  assert.equal(tiles.find((tile) => tile.label === "Drafts requested")?.note, "67% reached ready");
  assert.equal(tiles.find((tile) => tile.label === "AI cost per ready draft")?.value, "–");
  assert.equal(tiles.find((tile) => tile.label === "Emails sent")?.note, "1 send problem");
  assert.equal(stepName("FINDER"), "Address finder service");
});

test("company facts show only what Wikidata stated, with its date", () => {
  const facts = { website: "https://acme.example", hqLocation: "Pune", hqCountry: "India", employees: 1200, employeesAsOf: "2025-03-01", wikidataId: "Q42" };
  assert.equal(headquartersText(facts), "Pune, India");
  assert.equal(headquartersText({ ...facts, hqLocation: "Pune, India" }), "Pune, India");
  assert.equal(headquartersText({ ...facts, hqLocation: null }), "India");
  assert.equal(headquartersText(null), null);
  assert.match(companySizeText(facts) ?? "", /^1,200 employees as of March 2025$/);
  assert.equal(companySizeText({ ...facts, employeesAsOf: null }), "1,200 employees");
  assert.equal(companySizeText({ ...facts, employees: null }), null);
  assert.equal(wikidataUrl("Q42"), "https://www.wikidata.org/wiki/Q42");
});

test("admin calls send the session, and the CSRF token only when they change something", async () => {
  const originalFetch = globalThis.fetch;
  const calls: Array<{ url: string; init?: RequestInit }> = [];
  try {
    clearCsrfTokenCache();
    globalThis.fetch = (async (input: URL | RequestInfo, init?: RequestInit) => {
      calls.push({ url: String(input), init });
      if (String(input).endsWith("/auth/csrf")) return Response.json({ token: "csrf" });
      if (String(input).includes("/operations")) return Response.json(ops());
      if (init?.method === "POST") return Response.json(run({ status: "QUEUED" }), { status: 202 });
      return Response.json({ runs: [], recent: [], outcomes: {}, limits: { indexRecords: 3000, maxChecks: 40, maxAdded: 20, recheckDays: 30 } });
    }) as typeof fetch;

    await boardSearch();
    const started = await startBoardSearch(["LEVER", "ASHBY"], true);
    const figures = await outreachOperations(7);

    const api = calls.filter((call) => !call.url.endsWith("/auth/csrf"));
    assert.match(api[0].url, /\/api\/v1\/admin\/job-sources\/board-search$/);
    assert.equal(new Headers(api[0].init?.headers).get("X-CSRF-TOKEN"), null);
    assert.equal(api[1].init?.method, "POST");
    assert.equal(new Headers(api[1].init?.headers).get("X-CSRF-TOKEN"), "csrf");
    assert.deepEqual(JSON.parse(String(api[1].init?.body)), { providers: ["LEVER", "ASHBY"], revalidate: true });
    assert.match(api[2].url, /\/api\/v1\/admin\/outreach\/operations\?days=7$/);
    for (const call of api) assert.equal(call.init?.credentials, "include");
    assert.equal(started.status, "QUEUED");
    assert.equal(figures.credits.spent, 8);
  } finally {
    globalThis.fetch = originalFetch;
    clearCsrfTokenCache();
  }
});

test("a logo is used only when Lumio serves an accepted image for that employer", async () => {
  const originalFetch = globalThis.fetch;
  const urls: string[] = [];
  try {
    globalThis.fetch = (async (input: URL | RequestInfo, init?: RequestInit) => {
      urls.push(String(input));
      assert.equal(init?.credentials, "include");
      if (String(input).includes("/png-co/")) return new Response(new Uint8Array([0x89, 0x50]), { headers: { "Content-Type": "image/png" } });
      if (String(input).includes("/svg-co/")) return new Response("<svg/>", { headers: { "Content-Type": "image/svg+xml" } });
      if (String(input).includes("/down-co/")) throw new TypeError("network");
      return new Response(null, { status: 404 });
    }) as typeof fetch;

    assert.equal((await loadCompanyLogo("png-co"))?.size, 2);
    assert.equal(await loadCompanyLogo("svg-co"), null);
    assert.equal(await loadCompanyLogo("none-co"), null);
    assert.equal(await loadCompanyLogo("down-co"), null);
    assert.match(urls[0], /\/api\/v1\/companies\/png-co\/logo$/);
  } finally {
    globalThis.fetch = originalFetch;
  }
});
