import assert from "node:assert/strict";
import test from "node:test";

import { site } from "../lib/site.ts";

test("foundation copy names Lumio and states that no product data is loaded", () => {
  assert.equal(site.name, "Lumio");
  assert.match(site.emptyState, /No jobs, applications, or resume data/);
});
