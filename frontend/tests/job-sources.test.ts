import assert from "node:assert/strict";
import test from "node:test";

import type { SourceHealth } from "../lib/career-api.ts";
import { filterSources, groupCounts, isSyncing, needsAttention, sourceState, syncBlocker } from "../lib/job-sources.ts";

const source = (changes: Partial<SourceHealth>) =>
  ({ enabled: true, policyStatus: "APPROVED", termsReviewed: true, lastError: null, lastRun: null, lastSuccessfulRunAt: null, health: "NEVER_RUN", ...changes }) as SourceHealth;
const run = (status: string) => ({ status }) as SourceHealth["lastRun"];

test("sync now explains why it is unavailable", () => {
  assert.equal(syncBlocker(source({})), null);
  assert.equal(syncBlocker(source({ enabled: false })), "Enable the source to sync it.");
  assert.equal(syncBlocker(source({ policyStatus: "PENDING", termsReviewed: false })), "Approve this source to sync it.");
  assert.equal(syncBlocker(source({ policyStatus: "REJECTED", termsReviewed: false })), "The policy review rejected this source.");
  assert.equal(syncBlocker(source({ lastRun: run("RUNNING") })), "A sync is running.");
  assert.equal(syncBlocker(source({ lastRun: run("FAILED") })), null);
});

test("a running or queued last run means a sync is under way", () => {
  assert.ok(isSyncing(source({ lastRun: run("RUNNING") })));
  assert.ok(isSyncing(source({ lastRun: run("QUEUED") })));
  assert.ok(!isSyncing(source({ lastRun: run("COMPLETED") })));
  assert.ok(!isSyncing(source({})));
});

test("a source is not reported healthy until it is approved and has synced", () => {
  assert.equal(sourceState(source({ policyStatus: "PENDING", lastSuccessfulRunAt: "2026-12-04T00:00:00Z" })), "Awaiting policy review");
  assert.equal(sourceState(source({})), "Not synced yet");
  assert.equal(sourceState(source({ lastSuccessfulRunAt: "2026-12-04T00:00:00Z", health: "HEALTHY" })), "Healthy");
});

test("disabled, rejected and failing states take precedence", () => {
  assert.equal(sourceState(source({ enabled: false, health: "PAUSED" })), "Disabled");
  assert.equal(sourceState(source({ policyStatus: "REJECTED", health: "NOT_APPROVED" })), "Policy rejected");
  assert.equal(sourceState(source({ health: "FAILING", consecutiveFailures: 3 })), "Failing");
  assert.equal(sourceState(source({ health: "DEGRADED", consecutiveFailures: 1 })), "Degraded");
  assert.equal(sourceState(source({ health: "STALE" })), "Stale");
  assert.ok(needsAttention("Stale") && !needsAttention("Healthy"));
});

test("sources are grouped by what an operator does next", () => {
  const list = [
    source({ company: "Zeta", boardId: "zeta", provider: "KEKA", policyStatus: "PENDING" }),
    source({ company: "Acme", boardId: "acme", provider: "KEKA", policyStatus: "PENDING" }),
    source({ company: "Beta", boardId: "beta-hq", provider: "LEVER", health: "FAILING" }),
    source({ company: "Good", boardId: "good", provider: "LEVER", health: "HEALTHY" }),
    source({ company: "New", boardId: "new", provider: "ASHBY" }),
    source({ company: "Gone", boardId: "gone", provider: "ASHBY", enabled: false }),
    source({ company: "No", boardId: "no", provider: "ASHBY", policyStatus: "REJECTED" }),
  ];
  assert.deepEqual(groupCounts(list), { APPROVAL: 2, PROBLEM: 1, WAITING: 1, WORKING: 1, OFF: 2 });
  const names = (filter: Partial<Parameters<typeof filterSources>[1]>) =>
    filterSources(list, { group: "ALL", provider: "", query: "", ...filter }).map((item) => item.company);
  assert.deepEqual(names({ group: "APPROVAL", provider: "KEKA" }), ["Acme", "Zeta"]);
  assert.deepEqual(names({ query: " beta-HQ " }), ["Beta"]);
  assert.deepEqual(names({ group: "WORKING", query: "acme" }), []);
  assert.equal(names({}).length, 7);
});
