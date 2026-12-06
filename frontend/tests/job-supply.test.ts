import assert from "node:assert/strict";
import test from "node:test";

import { dayLabel, dayTotals, healthSummary, niceMax, percent } from "../lib/job-supply.ts";

test("health is listed worst first, without empty states, and counts what needs attention", () => {
  const summary = healthSummary({ HEALTHY: 4, FAILING: 1, STALE: 2, NEVER_RUN: 0, PAUSED: 1 });
  assert.deepEqual(summary.rows.map((row) => row.label), ["Failing", "Stale", "Healthy", "Disabled"]);
  assert.equal(summary.attention, 3);
  assert.equal(summary.total, 8);
});

test("axis maximums are round and never zero", () => {
  assert.deepEqual([0, 1, 3, 7, 12, 48, 51, 999].map(niceMax), [1, 1, 5, 10, 20, 50, 100, 1000]);
});

test("dates, shares and totals", () => {
  assert.equal(dayLabel("2026-12-06"), "6 Dec");
  assert.equal(percent(1, 3), 33);
  assert.equal(percent(5, 0), 0);
  assert.deepEqual(
    dayTotals([
      { date: "2026-12-05", added: 2, closed: 1, runsSucceeded: 3, runsFailed: 0 },
      { date: "2026-12-06", added: 1, closed: 0, runsSucceeded: 1, runsFailed: 2 },
    ]),
    { added: 3, closed: 1, runsSucceeded: 4, runsFailed: 2 },
  );
});
