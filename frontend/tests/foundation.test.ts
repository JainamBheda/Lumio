import assert from "node:assert/strict";
import test from "node:test";

import { site } from "../lib/site.ts";

test("foundation copy names Lumio and states that no product data is loaded", () => {
  assert.equal(site.name, "Lumio");
  assert.match(site.emptyState, /No jobs, applications, or resume data/);
});

test("development notice explicitly excludes product data", () => {
  assert.match(site.developmentNotice, /Development preview only/);
  for (const term of [
    "account",
    "job",
    "contact",
    "resume",
    "email",
    "application",
  ]) {
    assert.match(site.developmentNotice, new RegExp(term));
  }
});

test("workspace navigation covers the six foundation sections", () => {
  assert.deepEqual(
    site.appNav.map((item) => item.label),
    ["Dashboard", "Jobs", "Resume", "Applications", "Outreach", "Settings"],
  );

  const paths = site.appNav.map((item) => item.href);
  assert.equal(new Set(paths).size, paths.length);
  for (const path of paths) {
    assert.match(path, /^\/[a-z]+$/);
  }
});
