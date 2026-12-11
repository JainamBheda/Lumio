import assert from "node:assert/strict";
import test from "node:test";

import { clearCsrfTokenCache } from "../lib/auth-api.ts";
import {
  connectGmail, disconnectGmail, getGmail, gmailNotice, gmailStateText, isGoogleConsentUrl, type GmailStatus,
} from "../lib/gmail-api.ts";

function status(overrides: Partial<GmailStatus> = {}): GmailStatus {
  return { available: true, connected: false, reconnect: false, address: null, connectedAt: null, ...overrides };
}

test("connecting and disconnecting send the session and the CSRF token; reading the status doesn't", async () => {
  const originalFetch = globalThis.fetch;
  const calls: Array<{ url: string; init?: RequestInit }> = [];
  try {
    clearCsrfTokenCache();
    globalThis.fetch = (async (input: URL | RequestInfo, init?: RequestInit) => {
      calls.push({ url: String(input), init });
      if (String(input).endsWith("/auth/csrf")) return Response.json({ token: "csrf" });
      if (init?.method === "POST") return Response.json({ url: "https://accounts.google.com/o/oauth2/v2/auth?x=1" });
      return Response.json(status());
    }) as typeof fetch;

    await getGmail();
    const { url } = await connectGmail();
    await disconnectGmail();

    const api = calls.filter((call) => !call.url.endsWith("/auth/csrf"));
    assert.match(api[0].url, /\/api\/v1\/gmail$/);
    assert.equal(new Headers(api[0].init?.headers).get("X-CSRF-TOKEN"), null);
    assert.match(api[1].url, /\/api\/v1\/gmail\/connect$/);
    assert.equal(api[2].init?.method, "DELETE");
    for (const call of api) assert.equal(call.init?.credentials, "include");
    for (const call of api.slice(1)) assert.equal(new Headers(call.init?.headers).get("X-CSRF-TOKEN"), "csrf");
    assert.ok(url.startsWith("https://accounts.google.com/"));
  } finally {
    globalThis.fetch = originalFetch;
    clearCsrfTokenCache();
  }
});

test("only Google's own consent page is followed", () => {
  assert.equal(isGoogleConsentUrl("https://accounts.google.com/o/oauth2/v2/auth?client_id=x"), true);
  assert.equal(isGoogleConsentUrl("https://accounts.google.com.evil.example/o/oauth2"), false);
  assert.equal(isGoogleConsentUrl("http://accounts.google.com/o/oauth2"), false);
  assert.equal(isGoogleConsentUrl("javascript:alert(1)"), false);
  assert.equal(isGoogleConsentUrl("not a url"), false);
});

test("only known results from Google come back as a notice, in Lumio's own words", () => {
  assert.equal(gmailNotice("connected")?.tone, "success");
  for (const result of ["denied", "missing-scope", "extra-scope", "expired", "unavailable", "failed"]) {
    assert.equal(gmailNotice(result)?.tone, "error", result);
  }
  assert.equal(gmailNotice(["denied", "connected"])?.tone, "error");
  assert.equal(gmailNotice("<script>"), null);
  assert.equal(gmailNotice(undefined), null);
  assert.equal(gmailNotice(null), null);
});

test("the card says plainly whether Lumio can send and from which address", () => {
  assert.match(gmailStateText(status({ available: false })), /isn't switched on/);
  assert.equal(gmailStateText(status({ connected: true, address: "asha@mail.example" })),
    "Connected as asha@mail.example. Emails go out only when you click Send.");
  assert.match(gmailStateText(status({ reconnect: true, address: "asha@mail.example" })), /for asha@mail\.example\. Reconnect/);
  assert.match(gmailStateText(status()), /^Not connected\./);
});
