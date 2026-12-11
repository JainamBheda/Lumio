import assert from "node:assert/strict";
import test from "node:test";

import { clearCsrfTokenCache } from "../lib/auth-api.ts";
import {
  activeFilters, appendPage, applyChange, checklistSteps, EMPTY_FILTERS, getMatches, hideMatch, labelText, matchesQuery,
  metaLine, monogram, postedAgo, saveMatches, signalTone, skillChips, tabFromParam, tabParam, topIds,
  type MatchCard, type MatchCounts,
} from "../lib/matches-api.ts";

const signals = {
  title: { fit: "STRONG", target: "Software Engineer", detail: "Matches “Software Engineer”." },
  experience: { fit: "UNKNOWN", askedMinYears: null, askedMaxYears: null, candidateMonths: 0, detail: "" },
  skills: { fit: "PARTIAL", matched: 2, total: 4, detail: "2 of 4 skills the listing names." },
} as const;

function card(id: string, overrides: Partial<MatchCard> = {}): MatchCard {
  return {
    id, title: `Role ${id}`, company: "Acme Labs", location: "Pune", workMode: "ONSITE", employmentType: "FULL_TIME",
    level: "ENTRY", postedAt: "2026-12-01T00:00:00Z", status: "ACTIVE", saved: false, hidden: false, score: 80,
    label: "STRONG", eligibility: "ELIGIBLE", signals: structuredClone(signals) as MatchCard["signals"],
    matchedSkills: ["Java"], missingSkills: ["Docker"], explanation: null, source: "GREENHOUSE",
    sourceUrl: "https://boards.example/1", applyUrl: "https://boards.example/1/apply", lastVerifiedAt: "2026-12-05T00:00:00Z",
    ...overrides,
  };
}

test("the query carries the tab, filters and cursor, and sort only for Matches", () => {
  const matches = new URLSearchParams(matchesQuery("MATCHES", { ...EMPTY_FILTERS, role: " backend ", posted: "7" }, "RECENT", "abc"));
  assert.equal(matches.get("tab"), "MATCHES");
  assert.equal(matches.get("sort"), "RECENT");
  assert.equal(matches.get("role"), "backend");
  assert.equal(matches.get("posted"), "7");
  assert.equal(matches.get("cursor"), "abc");
  assert.equal(matches.get("location"), null);

  const saved = new URLSearchParams(matchesQuery("SAVED", EMPTY_FILTERS, "BEST", null));
  assert.equal(saved.get("sort"), null);
  assert.equal(saved.get("cursor"), null);
  assert.equal(saved.get("limit"), "20");
});

test("lists are read with the session cookie; hiding and bulk saving send the CSRF token", async () => {
  const originalFetch = globalThis.fetch; const calls: Array<{ url: string; init?: RequestInit }> = [];
  try {
    clearCsrfTokenCache();
    globalThis.fetch = (async (input: URL | RequestInfo, init?: RequestInit) => {
      calls.push({ url: String(input), init });
      if (String(input).endsWith("/auth/csrf")) return Response.json({ token: "csrf" });
      if (init?.method === "PUT") return new Response(null, { status: 204 });
      if (init?.method === "POST") return Response.json({ saved: 2 });
      return Response.json({ items: [], nextCursor: null, counts: { matches: 0, saved: 0, hidden: 0 }, status: { hasSkills: true, hasTargetTitles: true, scoreVersion: "match-v3" } });
    }) as typeof fetch;

    await getMatches("HIDDEN", EMPTY_FILTERS, "BEST", null);
    await hideMatch("job-1");
    const result = await saveMatches(["a", "b"]);

    assert.match(calls[0].url, /\/api\/v1\/matches\?tab=HIDDEN&limit=20$/);
    assert.equal(calls[0].init?.credentials, "include");
    const hide = calls.find((call) => call.init?.method === "PUT");
    assert.match(hide?.url ?? "", /\/api\/v1\/matches\/job-1\/hidden$/);
    assert.equal(new Headers(hide?.init?.headers).get("X-CSRF-TOKEN"), "csrf");
    const bulk = calls.find((call) => call.init?.method === "POST");
    assert.deepEqual(JSON.parse(String(bulk?.init?.body)), { jobIds: ["a", "b"] });
    assert.equal(result.saved, 2);
  } finally { globalThis.fetch = originalFetch; clearCsrfTokenCache(); }
});

test("the tab comes from the address bar and anything unknown is Matches", () => {
  assert.equal(tabFromParam("saved"), "SAVED");
  assert.equal(tabFromParam("HIDDEN"), "HIDDEN");
  assert.equal(tabFromParam("drafts"), "MATCHES");
  assert.equal(tabFromParam(null), "MATCHES");
  assert.equal(tabParam("MATCHES"), "");
  assert.equal(tabParam("SAVED"), "?tab=saved");
});

test("card text reads plainly and leaves out what a listing doesn't say", () => {
  assert.equal(labelText("STRONG"), "Strong match");
  assert.equal(labelText(null), "Below your match range");
  assert.equal(metaLine(card("1")), "Pune · On-site · Full time · Entry level");
  assert.equal(metaLine(card("2", { location: null, workMode: "UNKNOWN", employmentType: "INTERNSHIP", level: "INTERN" })), "Internship");
  assert.equal(monogram("Acme Labs"), "AL");
  assert.equal(monogram("zeta"), "ZE");
  assert.equal(monogram("  &  "), "?");
  const now = Date.parse("2026-12-06T12:00:00Z");
  assert.equal(postedAgo("2026-12-06T01:00:00Z", now), "Posted today");
  assert.equal(postedAgo("2026-12-05T01:00:00Z", now), "Posted yesterday");
  assert.equal(postedAgo("2026-11-26T12:00:00Z", now), "Posted 10 days ago");
  assert.equal(postedAgo("2026-11-01T12:00:00Z", now), "Posted 5 weeks ago");
  assert.equal(postedAgo(null, now), null);
});

test("matched skills come first and the rest are counted", () => {
  const chips = skillChips(["Java", "SQL"], ["Docker", "AWS", "Go", "Rust", "Kafka"], 4);
  assert.deepEqual(chips.shown.map((chip) => `${chip.name}:${chip.held}`), ["Java:true", "SQL:true", "Docker:false", "AWS:false"]);
  assert.equal(chips.more, 3);
  assert.equal(signalTone("MEETS"), "good");
  assert.equal(signalTone("CLOSE"), "partial");
  assert.equal(signalTone("OFF_TARGET"), "weak");
  assert.equal(signalTone("SOMETHING"), "unknown");
});

test("select top N skips listings already saved", () => {
  const items = [card("1", { saved: true }), card("2"), card("3"), card("4")];
  assert.deepEqual(topIds(items, 2), ["2", "3"]);
  assert.deepEqual(topIds(items, 10), ["2", "3", "4"]);
});

test("a new page never repeats a listing already shown", () => {
  assert.deepEqual(appendPage([card("1"), card("2")], [card("2"), card("3")]).map((item) => item.id), ["1", "2", "3"]);
});

test("saving and hiding update the list and counts the way the server will", () => {
  const counts: MatchCounts = { matches: 3, saved: 1, hidden: 0 };
  const items = [card("1"), card("2", { saved: true }), card("3")];

  const saved = applyChange("MATCHES", items, counts, "1", "save");
  assert.equal(saved.items.find((item) => item.id === "1")?.saved, true);
  assert.deepEqual(saved.counts, { matches: 3, saved: 2, hidden: 0 });

  const hidden = applyChange("MATCHES", items, counts, "2", "hide");
  assert.deepEqual(hidden.items.map((item) => item.id), ["1", "3"]);
  assert.deepEqual(hidden.counts, { matches: 2, saved: 0, hidden: 1 });

  const unsaved = applyChange("SAVED", [card("2", { saved: true })], counts, "2", "unsave");
  assert.equal(unsaved.items.length, 0);
  assert.equal(unsaved.counts.saved, 0);

  const restored = applyChange("HIDDEN", [card("4", { hidden: true })], { matches: 0, saved: 0, hidden: 1 }, "4", "unhide");
  assert.equal(restored.items.length, 0);
  assert.deepEqual(restored.counts, { matches: 1, saved: 0, hidden: 0 });

  // Saving a hidden listing moves it to Saved.
  const rescued = applyChange("HIDDEN", [card("5", { hidden: true })], { matches: 0, saved: 0, hidden: 1 }, "5", "save");
  assert.equal(rescued.items.length, 0);
  assert.deepEqual(rescued.counts, { matches: 0, saved: 1, hidden: 0 });

  // Repeating a change, or changing a listing that isn't shown, changes nothing.
  assert.deepEqual(applyChange("MATCHES", saved.items, saved.counts, "1", "save").counts, saved.counts);
  assert.equal(applyChange("MATCHES", items, counts, "missing", "hide").items, items);
});

test("filters count only what is set", () => {
  assert.equal(activeFilters(EMPTY_FILTERS), 0);
  assert.equal(activeFilters({ ...EMPTY_FILTERS, role: "  ", level: "MID", workMode: "REMOTE" }), 2);
});

test("the checklist marks each step from what is known", () => {
  const fresh = checklistSteps({ resumeConfirmed: false, drafts: 0 });
  assert.deepEqual(fresh.map((step) => step.done), [false, false, false]);
  assert.equal(fresh[2].detail, "0 of 3 drafts written");
  assert.equal(fresh[1].href, null);
  const later = checklistSteps({ resumeConfirmed: true, drafts: 7 });
  assert.deepEqual(later.map((step) => step.done), [true, false, true]);
  assert.equal(later[2].detail, "3 of 3 drafts written");
});

test("the Gmail step links to Settings unless sending is switched off, and is done once connected", () => {
  const off = checklistSteps({ resumeConfirmed: true, drafts: 0, gmail: "OFF" })[1];
  assert.equal(off.href, null);
  assert.match(off.detail, /isn't switched on/);
  const waiting = checklistSteps({ resumeConfirmed: true, drafts: 0, gmail: "NOT_CONNECTED" })[1];
  assert.deepEqual([waiting.done, waiting.href, waiting.title], [false, "/settings#inbox", "Connect Gmail"]);
  assert.equal(checklistSteps({ resumeConfirmed: true, drafts: 0, gmail: "RECONNECT" })[1].title, "Reconnect Gmail");
  assert.equal(checklistSteps({ resumeConfirmed: true, drafts: 0, gmail: "CONNECTED" })[1].done, true);
});
