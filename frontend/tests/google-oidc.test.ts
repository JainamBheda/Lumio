import assert from "node:assert/strict";
import test from "node:test";

import {
  AuthApiError,
  clearCsrfTokenCache,
  googleAuthorizationUrl,
  startGoogleLink,
} from "../lib/auth-api.ts";
import {
  CURRENT_PASSWORD_ERROR,
  validateCurrentPassword,
} from "../lib/auth-validation.ts";
import {
  LINK_PASSWORD_ERROR,
  OIDC_STATUSES,
  googleLinkErrorMessage,
  oidcStatusMessage,
  oidcStatusNoticeCopy,
  parseOidcStatus,
} from "../lib/google-oidc.ts";

type FetchCall = { url: string; init: RequestInit };

function jsonResponse(body: unknown, status: number): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "content-type": "application/json" },
  });
}

function requestUrl(input: RequestInfo | URL): string {
  if (typeof input === "string") {
    return input;
  }
  return input instanceof URL ? input.toString() : input.url;
}

function requestHeader(init: RequestInit, name: string): string | undefined {
  return new Headers(init.headers).get(name) ?? undefined;
}

test("googleAuthorizationUrl uses the configured API base once", () => {
  const original = process.env.NEXT_PUBLIC_API_BASE_URL;
  try {
    process.env.NEXT_PUBLIC_API_BASE_URL = "https://api.example.test/";
    assert.equal(
      googleAuthorizationUrl(),
      "https://api.example.test/oauth2/authorization/google",
    );

    delete process.env.NEXT_PUBLIC_API_BASE_URL;
    assert.equal(
      googleAuthorizationUrl(),
      "http://localhost:8080/oauth2/authorization/google",
    );
  } finally {
    if (original === undefined) {
      delete process.env.NEXT_PUBLIC_API_BASE_URL;
    } else {
      process.env.NEXT_PUBLIC_API_BASE_URL = original;
    }
  }
});

test("parseOidcStatus accepts only allowlisted single values", () => {
  for (const status of OIDC_STATUSES) {
    assert.equal(parseOidcStatus(status), status);
  }

  for (const value of [
    "success<script>",
    "",
    "LINKED",
    ["success"],
    ["linked", "success"],
    null,
    undefined,
    1,
  ]) {
    assert.equal(parseOidcStatus(value), undefined);
  }
});

test("oidcStatusMessage renders fixed copy for allowlisted statuses", () => {
  for (const status of OIDC_STATUSES) {
    for (const page of ["login", "settings"] as const) {
      const message = oidcStatusMessage(page, status);
      assert.ok(message && message.length > 0);
      assert.ok(!message.includes("oidc"));
      assert.ok(!message.includes("<"));
    }
  }

  assert.equal(
    oidcStatusMessage("settings", "linked"),
    "Google is now linked to your account.",
  );
  assert.equal(
    oidcStatusMessage("login", "link-required"),
    "That Google address already has a Pentalamp account. Sign in with your password (use Forgot password if you need to), then link Google from Settings.",
  );
  assert.equal(oidcStatusMessage("login", undefined), undefined);
});

test("oidcStatusNoticeCopy announces failures assertively and success politely", () => {
  const failure = oidcStatusNoticeCopy("login", "failed");
  assert.deepEqual(failure, {
    role: "alert",
    ariaLive: "assertive",
    title: "Google sign-in needs attention",
    message: oidcStatusMessage("login", "failed"),
  });

  const linkRequired = oidcStatusNoticeCopy("settings", "link-required");
  assert.equal(linkRequired?.role, "alert");
  assert.equal(linkRequired?.ariaLive, "assertive");

  const success = oidcStatusNoticeCopy("settings", "linked");
  assert.equal(success?.role, "status");
  assert.equal(success?.ariaLive, "polite");
  assert.equal(success?.title, "Google account");

  assert.equal(oidcStatusNoticeCopy("login", undefined), undefined);
});

test("validateCurrentPassword checks presence and the backend length cap", () => {
  assert.equal(validateCurrentPassword(""), CURRENT_PASSWORD_ERROR);
  assert.equal(validateCurrentPassword("short"), undefined);
  assert.equal(
    validateCurrentPassword("x".repeat(129)),
    "Enter a password of 128 characters or fewer.",
  );
});

test("startGoogleLink posts the current password through the CSRF contract", async () => {
  const originalFetch = globalThis.fetch;
  const calls: FetchCall[] = [];
  const password = "LegacyPass123";

  globalThis.fetch = (async (input: RequestInfo | URL, init?: RequestInit) => {
    const url = requestUrl(input);
    calls.push({ url, init: init ?? {} });
    if (url.endsWith("/api/v1/auth/csrf")) {
      return jsonResponse({ token: "csrf-token-123" }, 200);
    }
    if (url.endsWith("/api/v1/auth/google/link/start")) {
      return jsonResponse(
        { message: "Continue with Google to finish linking your account." },
        202,
      );
    }
    throw new Error(`Unexpected fetch: ${url}`);
  }) as typeof fetch;

  try {
    clearCsrfTokenCache();
    const result = await startGoogleLink(password);

    assert.equal(
      result.message,
      "Continue with Google to finish linking your account.",
    );

    const csrfCall = calls.find((call) => call.url.endsWith("/csrf"));
    assert.ok(csrfCall);
    assert.equal(csrfCall?.init.credentials, "include");

    const linkCall = calls.find((call) =>
      call.url.endsWith("/api/v1/auth/google/link/start"),
    );
    assert.ok(linkCall);
    assert.equal(linkCall?.init.method, "POST");
    assert.equal(linkCall?.init.credentials, "include");
    assert.equal(
      requestHeader(linkCall?.init ?? {}, "Content-Type"),
      "application/json",
    );
    assert.equal(
      requestHeader(linkCall?.init ?? {}, "X-CSRF-TOKEN"),
      "csrf-token-123",
    );
    assert.deepEqual(JSON.parse(String(linkCall?.init.body)), { password });
    assert.doesNotMatch(linkCall?.url ?? "", /password|token/i);
  } finally {
    globalThis.fetch = originalFetch;
    clearCsrfTokenCache();
  }
});

test("startGoogleLink failures never echo the submitted password", async () => {
  const originalFetch = globalThis.fetch;
  const password = "SuperSecretPassword123!";

  globalThis.fetch = (async (input: RequestInfo | URL) => {
    const url = requestUrl(input);
    if (url.endsWith("/api/v1/auth/csrf")) {
      return jsonResponse({ token: "csrf-token-123" }, 200);
    }
    if (url.endsWith("/api/v1/auth/google/link/start")) {
      return jsonResponse(
        { code: "UNAUTHORIZED", detail: `Bad password for ${password}` },
        401,
      );
    }
    throw new Error(`Unexpected fetch: ${url}`);
  }) as typeof fetch;

  try {
    clearCsrfTokenCache();
    await assert.rejects(startGoogleLink(password), (error: unknown) => {
      assert.ok(error instanceof AuthApiError);
      assert.equal(error.code, "UNAUTHORIZED");
      assert.equal(googleLinkErrorMessage(error), LINK_PASSWORD_ERROR);
      assert.ok(!error.message.includes(password));
      assert.ok(!googleLinkErrorMessage(error).includes(password));
      return true;
    });
  } finally {
    globalThis.fetch = originalFetch;
    clearCsrfTokenCache();
  }
});

test("an unconfigured Google sign-in is explained and points to email and password", () => {
  assert.equal(parseOidcStatus("unavailable"), "unavailable");
  const notice = oidcStatusNoticeCopy("login", "unavailable");
  assert.equal(notice?.role, "alert");
  assert.match(notice?.message ?? "", /email and password/);
});
