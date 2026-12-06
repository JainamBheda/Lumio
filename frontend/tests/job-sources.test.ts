import assert from "node:assert/strict";
import test from "node:test";

import type { SourceHealth } from "../lib/career-api.ts";
import { isSyncing, needsAttention, sourceState, syncBlocker } from "../lib/job-sources.ts";

const source = (changes: Partial<SourceHealth>) =>
  ({ enabled: true, policyStatus: "APPROVED", termsReviewed: true, lastError: null, lastRun: null, lastSuccessfulRunAt: null, health: "NEVER_RUN", ...changes }) as SourceHealth;
const run = (status: string) => ({ status }) as SourceHealth["lastRun"];

test("sync now explains why it is unavailable", () => {
  assert.equal(syncBlocker(source({})), null);
  assert.equal(syncBlocker(source({ enabled: false })), "Enable the source to sync it.");
  assert.equal(syncBlocker(source({ policyStatus: "PENDING", termsReviewed: false })), "Approve the policy review below to sync it.");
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
