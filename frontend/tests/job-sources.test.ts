import assert from "node:assert/strict";
import test from "node:test";

import type { SourceHealth } from "../lib/career-api.ts";
import { sourceState } from "../lib/job-sources.ts";

const source = (changes: Partial<SourceHealth>) =>
  ({ enabled: true, policyStatus: "APPROVED", lastError: null, lastRun: null, lastSuccessfulRunAt: null, ...changes }) as SourceHealth;

test("a source is not reported healthy until it is approved and has synced", () => {
  assert.equal(sourceState(source({ policyStatus: "PENDING", lastSuccessfulRunAt: "2026-12-04T00:00:00Z" })), "Awaiting policy review");
  assert.equal(sourceState(source({})), "Not synced yet");
  assert.equal(sourceState(source({ lastSuccessfulRunAt: "2026-12-04T00:00:00Z" })), "Healthy");
});

test("disabled, rejected and failing states take precedence", () => {
  assert.equal(sourceState(source({ enabled: false, lastError: "HTTP_503" })), "Disabled");
  assert.equal(sourceState(source({ policyStatus: "REJECTED" })), "Policy rejected");
  assert.equal(sourceState(source({ lastError: "HTTP_429" })), "Failing");
});
