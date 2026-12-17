import assert from "node:assert/strict";
import test from "node:test";

import { ApiError } from "../lib/api-client.ts";
import { activityAmount, createCreditStore, creditCount, creditStatus, getCredits, planName, type CreditSummary } from "../lib/credits-api.ts";

const summary: CreditSummary = { plan: "FREE", balance: 15, held: 1, available: 14, recent: [{ at: "2026-12-06T10:00:00Z", delta: 15, kind: "GRANT", reason: "Free plan" }] };

test("the balance is read with the session cookie and never cached", async () => {
  const originalFetch = globalThis.fetch; const calls: Array<{ url: string; init?: RequestInit }> = [];
  try {
    globalThis.fetch = (async (input: URL | RequestInfo, init?: RequestInit) => { calls.push({ url: String(input), init }); return Response.json(summary); }) as typeof fetch;
    const result = await getCredits();
    assert.equal(result.available, 14);
    assert.match(calls[0].url, /\/api\/v1\/credits\/me$/);
    assert.equal(calls[0].init?.credentials, "include");
    assert.equal(calls[0].init?.cache, "no-store");
  } finally { globalThis.fetch = originalFetch; }
});

test("a refused request keeps its status and problem code", async () => {
  const originalFetch = globalThis.fetch;
  try {
    globalThis.fetch = (async () => Response.json({ code: "INSUFFICIENT_CREDITS", detail: "You have no credits left." }, { status: 402 })) as typeof fetch;
    await assert.rejects(getCredits(), (error: unknown) => {
      assert.ok(error instanceof ApiError);
      assert.equal(error.status, 402);
      assert.equal(error.code, "INSUFFICIENT_CREDITS");
      assert.equal(error.message, "You have no credits left.");
      return true;
    });
    globalThis.fetch = (async () => new Response("", { status: 401 })) as typeof fetch;
    await assert.rejects(getCredits(), { message: "Sign in to continue." });
  } finally { globalThis.fetch = originalFetch; }
});

test("balance wording flags a low or empty balance", () => {
  assert.equal(creditCount(1), "1 credit");
  assert.equal(creditCount(0), "0 credits");
  assert.deepEqual(creditStatus({ available: 14 }), { label: "14 credits left", tone: "ok" });
  assert.deepEqual(creditStatus({ available: 3 }), { label: "3 credits left", tone: "low" });
  assert.deepEqual(creditStatus({ available: 1 }), { label: "1 credit left", tone: "low" });
  assert.deepEqual(creditStatus({ available: 0 }), { label: "No credits left", tone: "empty" });
  assert.equal(planName("FREE"), "Free plan");
  assert.equal(planName("PRO"), "Pro plan");
  assert.equal(activityAmount({ delta: 15 }), "+15");
  assert.equal(activityAmount({ delta: -1 }), "−1");
});

test("the shared store loads once for every part of the page and reports changes", async () => {
  let loads = 0; let clock = 0;
  const store = createCreditStore(async () => { loads += 1; return { ...summary, available: 14 - loads + 1 }; }, () => clock);
  const seen: string[] = [];
  const unsubscribe = store.subscribe(() => seen.push(store.getSnapshot().status));
  assert.equal(store.getSnapshot().status, "idle");
  await Promise.all([store.refresh(60_000), store.refresh(60_000)]);
  assert.equal(loads, 1);
  assert.equal(store.getSnapshot().summary?.available, 14);
  await store.refresh(60_000);
  assert.equal(loads, 1, "a fresh copy is reused");
  clock = 61_000;
  await store.refresh(60_000);
  assert.equal(loads, 2, "a stale copy is reloaded");
  await store.refresh();
  assert.equal(loads, 3, "a forced refresh always reloads");
  assert.equal(store.getSnapshot().summary?.available, 12);
  assert.deepEqual(seen.slice(0, 2), ["loading", "ready"]);
  unsubscribe();
  assert.equal(store.getServerSnapshot().status, "idle");
});

test("a failed reload keeps the last known balance", async () => {
  let fail = false;
  const store = createCreditStore(async () => { if (fail) throw new Error("Network down"); return summary; });
  await store.refresh();
  fail = true;
  await store.refresh();
  const state = store.getSnapshot();
  assert.equal(state.status, "ready");
  assert.equal(state.summary?.available, 14);
  assert.equal(state.error, "Network down");

  const empty = createCreditStore(async () => { throw new Error("Network down"); });
  await empty.refresh();
  assert.equal(empty.getSnapshot().status, "error");
});

test("resetting the balance forgets it, including a load still under way", async () => {
  let release: (value: CreditSummary) => void = () => undefined;
  const store = createCreditStore(() => new Promise<CreditSummary>((resolve) => { release = resolve; }));

  const earlier = store.refresh();
  store.reset();
  release(summary);
  await earlier;
  assert.equal(store.getSnapshot().summary, null, "an earlier account's balance never appears");
  assert.equal(store.getSnapshot().status, "idle");

  const next = store.refresh();
  release({ ...summary, available: 3 });
  await next;
  assert.equal(store.getSnapshot().summary?.available, 3);
});
