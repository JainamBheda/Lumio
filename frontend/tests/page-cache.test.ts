import assert from "node:assert/strict";
import test from "node:test";

import { createPageCache } from "../lib/page-cache.ts";

test("keeps the last copy and how old it is", () => {
  let clock = 1_000;
  const cache = createPageCache(() => clock);
  assert.equal(cache.get("matches"), null);
  assert.equal(cache.age("matches"), Infinity);
  cache.remember("matches", [1]);
  clock += 500;
  assert.deepEqual(cache.get("matches"), [1]);
  assert.equal(cache.age("matches"), 500);
});

test("drops the oldest copies past the limit and those asked for by prefix", () => {
  const cache = createPageCache(() => 0, 2);
  cache.remember("a:1", 1);
  cache.remember("a:2", 2);
  cache.remember("a:1", 1);
  cache.remember("b:1", 3);
  assert.equal(cache.get("a:2"), null);
  assert.equal(cache.get("a:1"), 1);
  cache.forget("a:");
  assert.equal(cache.get("a:1"), null);
  assert.equal(cache.get("b:1"), 3);
});

test("an answer that arrives after sign-out is not kept for the next account", async () => {
  const cache = createPageCache();
  let answer: (value: string) => void = () => undefined;
  const loading = cache.load("applications", () => new Promise<string>((resolve) => { answer = resolve; }));
  cache.clear();
  answer("someone else's");
  assert.equal(await loading, "someone else's");
  assert.equal(cache.get("applications"), null);
});

test("a failed load keeps the copy there was", async () => {
  const cache = createPageCache();
  cache.remember("x", 1);
  await assert.rejects(cache.load("x", () => Promise.reject(new Error("offline"))));
  assert.equal(cache.get("x"), 1);
});
