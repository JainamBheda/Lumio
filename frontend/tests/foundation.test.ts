import assert from "node:assert/strict";
import test from "node:test";

import { site } from "../lib/site.ts";

test("product copy names Pentalamp and documents empty local state", () => {
  assert.equal(site.name, "Pentalamp");
  assert.match(site.emptyState, /No jobs, applications, or resume data/);
});

test("development notice explains permitted and user-submitted job sources", () => {
  assert.match(site.developmentNotice, /Development preview/);
  assert.match(site.developmentNotice, /permitted configured sources/);
  assert.match(site.developmentNotice, /links you add yourself/);
});

test("workspace navigation covers candidate and admin sections", () => {
  assert.deepEqual(
    site.appNav.map((item) => item.label),
    ["Apply Jobs", "Dashboard", "Resume", "Applications", "Outreach", "Settings", "Admin"],
  );

  const paths = site.appNav.map((item) => item.href);
  assert.equal(new Set(paths).size, paths.length);
  for (const path of paths) {
    assert.match(path, /^\/[a-z]+$/);
  }
});
