import assert from "node:assert/strict";
import { readFile } from "node:fs/promises";
import { test } from "node:test";

import { origin, release } from "../build.mjs";

const read = (name) => readFile(new URL(`../src/${name}`, import.meta.url), "utf8");

test("a release talks only to the address it was built for", async () => {
  const files = release(await read("manifest.json"), origin("https://api.example.com/", "api"), origin("https://example.com", "app"));
  assert.deepEqual(JSON.parse(files.manifest).host_permissions, ["https://api.example.com/*"]);
  assert.match(files.config, /API_ORIGIN = "https:\/\/api\.example\.com"/);
  for (const value of [undefined, "example.com", "http://example.com", "https://example.com/path", "https://a:b@example.com"]) {
    assert.throws(() => origin(value, "api"), undefined, String(value));
  }
});

test("the extension asks for nothing it doesn't need and runs on no page by itself", async () => {
  const manifest = JSON.parse(await read("manifest.json"));
  assert.deepEqual(manifest.permissions, ["activeTab", "scripting", "storage"]);
  assert.deepEqual(manifest.host_permissions, ["http://localhost:8080/*"]);
  for (const key of ["content_scripts", "background", "web_accessible_resources", "externally_connectable", "optional_host_permissions"]) {
    assert.ok(!(key in manifest), key);
  }
});

test("nothing in the page script can send the form or reach the network", async () => {
  const page = await read("page.js");
  assert.doesNotMatch(page, /\.submit\(|requestSubmit|fetch\(|XMLHttpRequest|sendBeacon|WebSocket|chrome\./);
  for (const name of ["page.js", "popup.js", "match.js", "api.js"]) {
    assert.doesNotMatch(await read(name), /innerHTML|outerHTML|insertAdjacentHTML|\beval\(|new Function/, name);
  }
});
