import assert from "node:assert/strict";
import test from "node:test";

import { apiProxyOrigin, apiProxyRewrites } from "../lib/api-proxy.ts";
import { contactEmail, legal } from "../lib/legal.ts";

test("without an API address the site passes nothing on", () => {
  assert.equal(apiProxyOrigin(undefined), null);
  assert.equal(apiProxyOrigin("  "), null);
  assert.deepEqual(apiProxyRewrites(null), []);
});

test("API calls and both halves of provider sign-in are passed on, and nothing else", () => {
  const origin = apiProxyOrigin("https://api.example.com/");
  assert.equal(origin, "https://api.example.com");
  assert.deepEqual(apiProxyRewrites(origin), [
    { source: "/api/:path*", destination: "https://api.example.com/api/:path*" },
    { source: "/oauth2/:path*", destination: "https://api.example.com/oauth2/:path*" },
    { source: "/login/oauth2/:path*", destination: "https://api.example.com/login/oauth2/:path*" },
  ]);
});

test("an address that can't work stops the build", () => {
  for (const wrong of ["api.example.com", "http://api.example.com", "https://api.example.com/api/v1", "https://api.example.com/?a=1"]) {
    assert.throws(() => apiProxyOrigin(wrong), /LUMIO_API_PROXY_ORIGIN/, wrong);
  }
  assert.equal(apiProxyOrigin("http://localhost:8180"), "http://localhost:8180");
});

test("the legal pages name PentaLamp and show only a real contact address", () => {
  assert.equal(legal.name, "PentaLamp");
  assert.equal(contactEmail(" help@example.com "), "help@example.com");
  for (const missing of [undefined, "", "help", "help@example"]) assert.equal(contactEmail(missing), null);
});
