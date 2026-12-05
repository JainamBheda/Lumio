import { clearCsrfTokenCache, register } from "../lib/auth-api.ts";
import assert from "node:assert/strict";
import test from "node:test";

import {
  EMAIL_ERROR,
  GENERIC_ERROR,
  PASSWORD_ERROR,
  TOKEN_ERROR,
  mapProblemToFormErrors,
  validateEmail,
  validatePassword,
  validateToken,
} from "../lib/auth-validation.ts";

test("validateEmail rejects invalid addresses and accepts a valid one", () => {
  assert.equal(validateEmail("not-an-email"), EMAIL_ERROR);
  assert.equal(validateEmail("missing@domain"), EMAIL_ERROR);
  assert.equal(validateEmail("  "), EMAIL_ERROR);
  assert.equal(validateEmail("student@example.com"), undefined);
});

test("validatePassword enforces the backend password policy", () => {
  assert.equal(validatePassword(""), PASSWORD_ERROR);
  assert.equal(validatePassword("short"), PASSWORD_ERROR);
  assert.equal(validatePassword("letters-only-passphrase"), PASSWORD_ERROR);
  assert.equal(validatePassword("123456789012"), PASSWORD_ERROR);
  assert.equal(validatePassword("StudentPass123"), undefined);
});

test("validateToken rejects an empty token", () => {
  assert.equal(validateToken(""), TOKEN_ERROR);
  assert.equal(validateToken("   "), TOKEN_ERROR);
  assert.equal(validateToken("reset-token-123"), undefined);
});

test("problem mapping returns fixed generic messages", () => {
  const unauthorized = mapProblemToFormErrors({
    code: "UNAUTHORIZED",
    detail: "Invalid credentials for this account",
  });
  assert.equal(unauthorized.message, "The email or password is incorrect.");
  assert.deepEqual(unauthorized.fieldErrors, {});

  const unknown = mapProblemToFormErrors({ code: "SOMETHING_UNEXPECTED" });
  assert.equal(unknown.message, GENERIC_ERROR);
  assert.deepEqual(unknown.fieldErrors, {});
});

test("problem mapping maps violations to fixed field errors", () => {
  const result = mapProblemToFormErrors({
    code: "VALIDATION_FAILED",
    detail: "Validation failed",
    violations: [
      { field: "email", message: "server text must not be shown" },
      { field: "password", code: "WEAK_PASSWORD", message: "leaked detail" },
      { field: "unknown", message: "ignored" },
    ],
  });

  assert.deepEqual(result.fieldErrors, {
    email: EMAIL_ERROR,
    password: "Check your password and try again.",
  });
  assert.equal(result.message, "Please correct the highlighted fields.");
});

test("problem mapping never echoes a submitted password value", () => {
  const password = "SuperSecretPassword123!";
  const result = mapProblemToFormErrors({
    code: "UNAUTHORIZED",
    detail: `Login failed for ${password}`,
    violations: [
      {
        field: "password",
        message: `Bad password: ${password}`,
        detail: `Exception: ${password}`,
      },
    ],
  });

  assert.ok(!result.message.includes(password));
  assert.ok(!Object.values(result.fieldErrors).some((message) => message?.includes(password)));
});

test("signing up with a registered email is reported once, with a clear next step", async () => {
  const originalFetch = globalThis.fetch;
  let attempts = 0;
  try {
    clearCsrfTokenCache();
    globalThis.fetch = (async (input: URL | RequestInfo) => {
      if (String(input).endsWith("/auth/csrf")) return Response.json({ token: "csrf" });
      attempts += 1;
      return Response.json({ code: "EMAIL_ALREADY_EXISTS" }, { status: 409 });
    }) as typeof fetch;
    await assert.rejects(register("student@example.com", "StudentPass123"), /already exists/);
    assert.equal(attempts, 1);
  } finally {
    globalThis.fetch = originalFetch;
    clearCsrfTokenCache();
  }
});
