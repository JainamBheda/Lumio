import assert from "node:assert/strict";
import test from "node:test";

import { activeFilterCount, attribution, freshness, pageCount, sourceLabel } from "../lib/job-search.ts";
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

test("feed listings name the feed and link to its listing", () => {
  const remote = attribution({ source: "REMOTE_OK", sourceUrl: "https://remoteok.com/remote-jobs/1" });
  assert.deepEqual(remote, { credit: "via Remote OK", linkLabel: "View on Remote OK", href: "https://remoteok.com/remote-jobs/1" });
  assert.equal(attribution({ source: "JOBICY", sourceUrl: "https://jobicy.com/jobs/1" }).credit, "via Jobicy");
  assert.equal(attribution({ source: "LEVER", sourceUrl: "https://jobs.lever.co/x/1" }).linkLabel, "View original listing");
  assert.equal(sourceLabel("SOMETHING_NEW"), "something_new");
  // The keyed search feeds are credited too; company boards are not feeds.
  assert.deepEqual(attribution({ source: "ADZUNA", sourceUrl: "https://www.adzuna.in/details/7" }),
    { credit: "Jobs by Adzuna", linkLabel: "View on Adzuna", href: "https://www.adzuna.in/details/7" });
  assert.equal(attribution({ source: "JOOBLE", sourceUrl: "https://jooble.org/desc/1" }).credit, "via Jooble");
  assert.equal(attribution({ source: "WORKDAY", sourceUrl: "https://acme.wd3.myworkdayjobs.com/x" }).credit, "Workday");
  assert.equal(sourceLabel("SMARTRECRUITERS"), "SmartRecruiters");
});

test("reminder times are shown in the stated zone and survive a round trip", () => {
  assert.match(formatInZone("2030-01-15T04:00:00Z", "Asia/Kolkata"), /9:30.*\(Asia\/Kolkata\)/i);
  assert.match(formatInZone("2030-01-15T04:00:00Z", "Not/AZone"), /\(UTC\)/);
  const local = toLocalInput(new Date("2030-01-15T04:00:00Z"));
  assert.equal(localInputToIso(local), "2030-01-15T04:00:00.000Z");
  assert.equal(localInputToIso(""), null);
});
