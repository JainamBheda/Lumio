import assert from "node:assert/strict";
import test from "node:test";

import { eligibilityLabel, resultLabel, scoreLabel } from "../lib/match-labels.ts";

test("a missing score is explained rather than shown as zero", () => {
  assert.equal(scoreLabel(null), "Not enough data to estimate compatibility");
  assert.equal(scoreLabel(0), "Compatibility estimate: 0%");
});

test("verdicts and checks use plain language", () => {
  assert.equal(eligibilityLabel("POTENTIALLY_ELIGIBLE"), "Potentially eligible");
  assert.equal(eligibilityLabel("anything else"), "Not enough information");
  assert.equal(resultLabel("UNKNOWN"), "Unclear");
  assert.equal(resultLabel("UNKNOWN", false), "Not stated");
});
