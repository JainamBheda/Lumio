import assert from "node:assert/strict";
import test from "node:test";

import { activeFilterCount, freshness, pageCount } from "../lib/job-search.ts";
import { formatInZone, localInputToIso, toLocalInput } from "../lib/time.ts";

const now = Date.parse("2026-12-20T00:00:00Z");

test("paging and sorting are not counted as filters", () => {
  assert.equal(activeFilterCount({ query: "java", location: "", sort: "NEWEST", page: 2, size: 20 }), 1);
  assert.equal(pageCount(41, 20), 3);
  assert.equal(pageCount(0, 20), 1);
});

test("stale, closed and unverified listings are never presented as current", () => {
  const job = { status: "ACTIVE", source: "LEVER", lastVerifiedAt: "2026-12-19T00:00:00Z" };
  assert.deepEqual(freshness(job, now), { label: "Checked 1 day ago", reliable: true });
  assert.equal(freshness({ ...job, lastVerifiedAt: "2026-12-01T00:00:00Z" }, now).reliable, false);
  assert.equal(freshness({ ...job, status: "CLOSED" }, now).label, "Closed");
  assert.equal(freshness({ ...job, source: "USER_SUBMITTED" }, now).reliable, false);
});

test("reminder times are shown in the stated zone and survive a round trip", () => {
  assert.match(formatInZone("2030-01-15T04:00:00Z", "Asia/Kolkata"), /9:30.*\(Asia\/Kolkata\)/i);
  assert.match(formatInZone("2030-01-15T04:00:00Z", "Not/AZone"), /\(UTC\)/);
  const local = toLocalInput(new Date("2030-01-15T04:00:00Z"));
  assert.equal(localInputToIso(local), "2030-01-15T04:00:00.000Z");
  assert.equal(localInputToIso(""), null);
});
