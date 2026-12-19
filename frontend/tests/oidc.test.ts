import assert from "node:assert/strict";
import test from "node:test";

import {
  AuthApiError,
  clearCsrfTokenCache,
  oidcAuthorizationUrl,
  startOidcLink,
} from "../lib/auth-api.ts";
import {
  CURRENT_PASSWORD_ERROR,
  validateCurrentPassword,
} from "../lib/auth-validation.ts";
import {
  LINK_PASSWORD_ERROR,
  OIDC_STATUSES,
  oidcLinkErrorMessage,
  oidcStatusMessage,
  oidcStatusNoticeCopy,
  parseOidcProvider,
  parseOidcStatus,
} from "../lib/oidc.ts";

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

test("oidcAuthorizationUrl uses the configured API base once", () => {
  const original = process.env.NEXT_PUBLIC_API_BASE_URL;
  try {
    process.env.NEXT_PUBLIC_API_BASE_URL = "https://api.example.test/";
    assert.equal(
      oidcAuthorizationUrl("google"),
      "https://api.example.test/oauth2/authorization/google",
    );

    delete process.env.NEXT_PUBLIC_API_BASE_URL;
    assert.equal(
      oidcAuthorizationUrl("google"),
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

test("startOidcLink posts the current password through the CSRF contract", async () => {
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
    const result = await startOidcLink("google", password);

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

test("startOidcLink failures never echo the submitted password", async () => {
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
    await assert.rejects(startOidcLink("google", password), (error: unknown) => {
      assert.ok(error instanceof AuthApiError);
      assert.equal(error.code, "UNAUTHORIZED");
      assert.equal(oidcLinkErrorMessage("google", error), LINK_PASSWORD_ERROR);
      assert.ok(!error.message.includes(password));
      assert.ok(!oidcLinkErrorMessage("google", error).includes(password));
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

test("LinkedIn has its own sign-in address, link request and copy", async () => {
  assert.match(oidcAuthorizationUrl("linkedin"), /\/oauth2\/authorization\/linkedin$/);

  for (const page of ["login", "settings"] as const) {
    for (const status of OIDC_STATUSES) {
      const notice = oidcStatusNoticeCopy(page, status, "linkedin");
      assert.match(notice?.title ?? "", /LinkedIn/);
      assert.match(notice?.message ?? "", /LinkedIn/);
      assert.doesNotMatch(`${notice?.title} ${notice?.message}`, /Google/);
    }
  }
  assert.match(oidcLinkErrorMessage("linkedin", new Error("boom")), /LinkedIn linking/);

  const originalFetch = globalThis.fetch;
  const urls: string[] = [];
  globalThis.fetch = (async (input: RequestInfo | URL) => {
    const url = requestUrl(input);
    urls.push(url);
    return url.endsWith("/csrf")
      ? jsonResponse({ token: "csrf-token-123" }, 200)
      : jsonResponse({ message: "Continue with LinkedIn to finish linking your account." }, 202);
  }) as typeof fetch;
  try {
    clearCsrfTokenCache();
    await startOidcLink("linkedin", "LegacyPass123");
    assert.ok(urls.at(-1)?.endsWith("/api/v1/auth/linkedin/link/start"));
  } finally {
    globalThis.fetch = originalFetch;
    clearCsrfTokenCache();
  }
});

test("parseOidcProvider accepts only LinkedIn's exact name and otherwise means Google", () => {
  assert.equal(parseOidcProvider("linkedin"), "linkedin");
  for (const value of [undefined, "", "google", "LinkedIn", "linkedin<script>", ["linkedin"], null]) {
    assert.equal(parseOidcProvider(value), "google");
  }
});
