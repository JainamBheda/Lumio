import assert from "node:assert/strict";
import test from "node:test";

import { clearCsrfTokenCache } from "../lib/auth-api.ts";
import { createExtensionKey, extensionStateText, getExtension, revokeExtensionKey, type ExtensionStatus } from "../lib/extension-api.ts";

const none: ExtensionStatus = { available: true, storeUrl: null, connected: false, createdAt: null, lastUsedAt: null };

test("creating and removing a key send the session and the CSRF token; reading the status doesn't", async () => {
  const originalFetch = globalThis.fetch;
  const calls: Array<{ url: string; init?: RequestInit }> = [];
  try {
    clearCsrfTokenCache();
    globalThis.fetch = (async (input: URL | RequestInfo, init?: RequestInit) => {
      calls.push({ url: String(input), init });
      if (String(input).endsWith("/auth/csrf")) return Response.json({ token: "csrf" });
      return Response.json(init?.method === "POST" ? { key: "plx_x", status: { ...none, connected: true } } : none);
    }) as typeof fetch;

    assert.equal((await getExtension()).connected, false);
    assert.equal((await createExtensionKey()).key, "plx_x");
    await revokeExtensionKey();

    const api = calls.filter((call) => !call.url.endsWith("/auth/csrf"));
    assert.deepEqual(api.map((call) => call.init?.method ?? "GET"), ["GET", "POST", "DELETE"]);
    for (const call of api) {
      assert.match(call.url, /\/api\/v1\/extension-key$/);
      assert.equal(call.init?.credentials, "include");
      assert.equal(new Headers(call.init?.headers).get("X-CSRF-TOKEN"), call.init?.method ? "csrf" : null);
    }
  } finally {
    globalThis.fetch = originalFetch;
    clearCsrfTokenCache();
  }
});

test("the card says when the key was made and last used", () => {
  const day = (iso: string) => iso.slice(0, 10);
  assert.equal(extensionStateText(none, day), "Not connected.");
  const made = { ...none, connected: true, createdAt: "2026-12-19T10:00:00Z" };
  assert.equal(extensionStateText(made, day), "Key created on 2026-12-19, not used yet.");
  assert.equal(extensionStateText({ ...made, lastUsedAt: "2026-12-20T10:00:00Z" }, day), "Key created on 2026-12-19, last used on 2026-12-20.");
});
